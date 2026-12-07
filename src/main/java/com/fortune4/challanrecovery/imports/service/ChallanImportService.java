package com.fortune4.challanrecovery.imports.service;

import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.batchInsertRejects;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.buildReject;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.errorMessage;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.isBlank;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.parseEnum;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.setNullableString;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.updateRunProgress;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Array;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.challan.entity.Challan;
import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.enums.VehicleType;
import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.client.ChallanPortalClient;
import com.fortune4.challanrecovery.imports.dto.PortalChallan;
import com.fortune4.challanrecovery.imports.dto.PortalPage;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

@Service
public class ChallanImportService implements FeedProcessor {

	private static final Logger log = LoggerFactory.getLogger(ChallanImportService.class);
	private static final Duration OVERLAP = Duration.ofMinutes(5);
	private static final int FILE_CHUNK = 1000;
	private static final Set<String> SOURCES = Set.of("echallan", "state_portal");

	private static final String UPSERT_CHALLAN_SQL = """
			INSERT INTO challan (
			    challan_no, vehicle_no, vehicle_type, offence_code, offence_desc,
			    amount_paise, issued_at, location, division_code, status,
			    owner_name, owner_mobile, evidence_url, due_date, portal_updated_at, source
			) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (challan_no) DO UPDATE SET
			    vehicle_no = EXCLUDED.vehicle_no,
			    vehicle_type = EXCLUDED.vehicle_type,
			    offence_code = EXCLUDED.offence_code,
			    offence_desc = EXCLUDED.offence_desc,
			    amount_paise = EXCLUDED.amount_paise,
			    issued_at = EXCLUDED.issued_at,
			    location = EXCLUDED.location,
			    division_code = EXCLUDED.division_code,
			    status = EXCLUDED.status,
			    owner_name = COALESCE(EXCLUDED.owner_name, challan.owner_name),
			    owner_mobile = COALESCE(EXCLUDED.owner_mobile, challan.owner_mobile),
			    evidence_url = EXCLUDED.evidence_url,
			    due_date = EXCLUDED.due_date,
			    portal_updated_at = EXCLUDED.portal_updated_at
			WHERE challan.portal_updated_at IS NULL
			   OR EXCLUDED.portal_updated_at > challan.portal_updated_at
			""";

	private final ChallanPortalClient client;
	private final SyncRunRepository runs;
	private final TransactionTemplate tx;
	private final JdbcTemplate jdbc;
	private final ChallanCsvParser csvParser;

	public ChallanImportService(ChallanPortalClient client, SyncRunRepository runs, TransactionTemplate tx,
			JdbcTemplate jdbc, ChallanCsvParser csvParser) {
		this.client = client;
		this.runs = runs;
		this.tx = tx;
		this.jdbc = jdbc;
		this.csvParser = csvParser;
	}

	@Override
	public boolean supports(String source) {
		return SOURCES.contains(source);
	}

	@Override
	public void process(String source, Long runId, Instant since, ImportCounts counts) {
		String cursor = null;
		do {
			PortalPage page = client.fetchPending(source, since, cursor);

			if (page == null) {
				throw new IllegalStateException("Portal API returned a null response");
			}

			if (page.data() == null) {
				throw new IllegalStateException("Portal API response contains null data");
			}

			String nextCursor = page.hasMore() ? page.nextCursor() : null;

			if (page.hasMore() && nextCursor == null) {
				throw new IllegalStateException("API says more pages are available but nextCursor is null");
			}

			tx.executeWithoutResult(transaction -> {
				processPage(runId, source, page.data(), counts);
				updateRunProgress(jdbc, runId, counts, nextCursor);
			});

			cursor = nextCursor;

		} while (cursor != null);
	}

	public SyncRun startRun(String source) {
		if (!SOURCES.contains(source)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unknown source: " + source);
		}
		if (runs.existsBySourceAndStatus(source, SyncRunStatus.RUNNING)) {
			throw new ApiException(HttpStatus.CONFLICT, "RUN_IN_PROGRESS",
					"A run is already in progress for " + source);
		}
		try {
			return runs.saveAndFlush(SyncRun.start(source));
		} catch (DataIntegrityViolationException e) { // lost a race with another request
			throw new ApiException(HttpStatus.CONFLICT, "RUN_IN_PROGRESS",
					"A run is already in progress for " + source);
		}
	}

	public SyncRun executeRun(Long runId) {
		SyncRun run = runs.findById(runId)
				.orElseThrow(() -> new IllegalArgumentException("Sync run not found: " + runId));

		String source = run.getSource();
		ImportCounts counts = new ImportCounts();

		try {
			Instant since = runs.findFirstBySourceAndStatusOrderByStartedAtDesc(source, SyncRunStatus.SUCCESS)
					.map(r -> r.getStartedAt().minus(OVERLAP)).orElse(null);

			process(source, run.getId(), since, counts);

			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			log.error("Sync run {} failed for source {}", runId, source, e);
			run.finish(SyncRunStatus.FAILED, counts, errorMessage(e));
		}

		return runs.save(run);
	}

	public SyncRun executeFileRun(Long runId, String source, Path csvPath) {
		SyncRun run = runs.findById(runId)
				.orElseThrow(() -> new IllegalArgumentException("Sync run not found: " + runId));

		ImportCounts counts = new ImportCounts();
		try (InputStream in = Files.newInputStream(csvPath)) {
			csvParser.parseInChunks(in, FILE_CHUNK, (rows, errors) -> tx.executeWithoutResult(t -> {
				if (!errors.isEmpty()) {
					List<RejectedRecord> parseRejects = new ArrayList<>(errors.size());
					for (var e : errors) {
						parseRejects.add(buildReject(run.getId(), e.challanNo(), e.vehicleNo(), e.reason(), e.detail()));
						counts.received++;
						counts.rejected++;
					}
					batchInsertRejects(jdbc, parseRejects);
				}
				if (!rows.isEmpty()) {
					processPage(run.getId(), source, rows, counts);
				}
				updateRunProgress(jdbc, run.getId(), counts, null);
			}));
			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			log.error("File import run {} failed for source {}", runId, source, e);
			run.finish(SyncRunStatus.FAILED, counts, errorMessage(e));
		} finally {
			try {
				Files.deleteIfExists(csvPath);
			} catch (IOException ioe) {
				log.warn("Could not delete temp CSV file {}", csvPath, ioe);
			}
		}

		return runs.save(run);
	}

	public SyncRun runImport(String source) {
		return executeRun(startRun(source).getId());
	}

	public SyncRun runFile(String source, ChallanCsvParser.Result file) {
		SyncRun run = startRun(source);
		ImportCounts counts = new ImportCounts();
		try {
			if (!file.errors().isEmpty()) {
				tx.executeWithoutResult(t -> {
					List<RejectedRecord> parseRejects = new ArrayList<>(file.errors().size());
					for (var e : file.errors()) {
						parseRejects.add(buildReject(run.getId(), e.challanNo(), e.vehicleNo(), e.reason(), e.detail()));
						counts.received++;
						counts.rejected++;
					}
					batchInsertRejects(jdbc, parseRejects);
					updateRunProgress(jdbc, run.getId(), counts, null);
				});
			}

			List<PortalChallan> rows = file.rows();
			for (int i = 0; i < rows.size(); i += FILE_CHUNK) {
				List<PortalChallan> chunk = rows.subList(i, Math.min(i + FILE_CHUNK, rows.size()));
				tx.executeWithoutResult(t -> {
					processPage(run.getId(), source, chunk, counts);
					updateRunProgress(jdbc, run.getId(), counts, null);
				});
			}
			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			log.error("File sync run {} failed for source {}", run.getId(), source, e);
			run.finish(SyncRunStatus.FAILED, counts, errorMessage(e));
		}
		return runs.save(run);
	}

	public SyncRun getRun(String source, Long runId) {
		return runs.findById(runId).filter(r -> r.getSource().equals(source))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such run."));
	}

	private void processPage(Long runId, String source, List<PortalChallan> records, ImportCounts c) {
		if (records.isEmpty()) {
			return;
		}

		List<RejectedRecord> pageRejects = new ArrayList<>();
		List<Challan> validIncoming = new ArrayList<>(records.size());

		for (PortalChallan p : records) {
			c.received++;
			Rejection rej = validate(p);
			if (rej != null) {
				pageRejects.add(buildReject(runId, p.challanNo(), p.vehicleNo(), rej.reason(), rej.detail()));
				c.rejected++;
				continue;
			}
			validIncoming.add(toChallan(p, source));
		}

		if (!pageRejects.isEmpty()) {
			batchInsertRejects(jdbc, pageRejects);
		}

		if (validIncoming.isEmpty()) {
			return;
		}

		List<String> challanNos = validIncoming.stream().map(Challan::getChallanNo).distinct().toList();
		Map<String, Instant> existingUpdatedAt = fetchExistingUpdatedAt(challanNos);
		Map<String, Challan> upsertByChallanNo = new LinkedHashMap<>();

		for (Challan incoming : validIncoming) {
			String no = incoming.getChallanNo();
			Instant existingTs = existingUpdatedAt.get(no);
			Instant incomingTs = incoming.getPortalUpdatedAt();

			if (existingTs == null) {
				c.inserted++;
				existingUpdatedAt.put(no, incomingTs);
				upsertByChallanNo.put(no, incoming);
			} else if (incomingTs != null && incomingTs.isAfter(existingTs)) {
				c.updated++;
				existingUpdatedAt.put(no, incomingTs);
				mergePendingUpsert(upsertByChallanNo, incoming);
			} else {
				c.unchanged++;
			}
		}

		if (!upsertByChallanNo.isEmpty()) {
			batchUpsertChallans(new ArrayList<>(upsertByChallanNo.values()));
		}
	}

	private static void mergePendingUpsert(Map<String, Challan> upsertByChallanNo, Challan incoming) {
		Challan prev = upsertByChallanNo.get(incoming.getChallanNo());
		if (prev != null) {
			// Preserve owner details and original source just like Challan.copyPortalFieldsFrom
			if (incoming.getOwnerName() == null) {
				incoming.setOwnerName(prev.getOwnerName());
			}
			if (incoming.getOwnerMobile() == null) {
				incoming.setOwnerMobile(prev.getOwnerMobile());
			}
			incoming.setSource(prev.getSource());
		}
		upsertByChallanNo.put(incoming.getChallanNo(), incoming);
	}

	private Map<String, Instant> fetchExistingUpdatedAt(List<String> challanNos) {
		Map<String, Instant> map = new HashMap<>(challanNos.size() * 2);
		jdbc.query(con -> {
			PreparedStatement ps = con
					.prepareStatement("SELECT challan_no, portal_updated_at FROM challan WHERE challan_no = ANY(?)");
			Array arr = con.createArrayOf("varchar", challanNos.toArray(String[]::new));
			ps.setArray(1, arr);
			return ps;
		}, rs -> {
			Timestamp ts = rs.getTimestamp("portal_updated_at");
			map.put(rs.getString("challan_no"), ts != null ? ts.toInstant() : null);
		});
		return map;
	}

	private void batchUpsertChallans(List<Challan> batch) {
		jdbc.batchUpdate(UPSERT_CHALLAN_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				Challan ch = batch.get(i);
				ps.setString(1, ch.getChallanNo());
				ps.setString(2, ch.getVehicleNo());
				setNullableString(ps, 3, ch.getVehicleType() != null ? ch.getVehicleType().name() : null);
//				ps.setString(3, ch.getVehicleType().name());
				ps.setString(4, ch.getOffenceCode());
				ps.setString(5, ch.getOffenceDesc());
				ps.setLong(6, ch.getAmountPaise());
				ps.setTimestamp(7, Timestamp.from(ch.getIssuedAt()));
				setNullableString(ps, 8, ch.getLocation());
				ps.setString(9, ch.getDivisionCode());
				ps.setString(10, ch.getStatus().name());
				setNullableString(ps, 11, ch.getOwnerName());
				setNullableString(ps, 12, ch.getOwnerMobile());
				setNullableString(ps, 13, ch.getEvidenceUrl());
				if (ch.getDueDate() != null) {
					ps.setDate(14, Date.valueOf(ch.getDueDate()));
				} else {
					ps.setNull(14, Types.DATE);
				}
				ps.setTimestamp(15, Timestamp.from(ch.getPortalUpdatedAt()));
				ps.setString(16, ch.getSource());
			}

			@Override
			public int getBatchSize() {
				return batch.size();
			}
		});
	}

	private Rejection validate(PortalChallan p) {
		String missing = firstMissing(p);
		if (missing != null)
			return new Rejection(RejectReason.MISSING_FIELD, missing + " is missing");
		if (p.amountPaise() <= 0)
			return new Rejection(RejectReason.INVALID_AMOUNT, "amount must be above zero");
		if (!isBlank(p.vehicleType()) && parseEnum(VehicleType.class, p.vehicleType()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown vehicle_type " + p.vehicleType());
//		if (parseEnum(VehicleType.class, p.vehicleType()) == null)
//			return new Rejection(RejectReason.INVALID_VALUE, "unknown vehicle_type " + p.vehicleType());
		if (parseEnum(ChallanStatus.class, p.status()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown status " + p.status());
		if (p.ownerMobile() != null && !p.ownerMobile().isBlank() && !p.ownerMobile().matches("\\d{10}"))
			return new Rejection(RejectReason.INVALID_MOBILE, "owner_mobile is not 10 digits");
		if (p.challanNo().trim().length() > 40)
			return new Rejection(RejectReason.INVALID_VALUE, "challan_no exceeds 40 characters");
		if (p.vehicleNo().replaceAll("\\s", "").length() > 15)
			return new Rejection(RejectReason.INVALID_VALUE, "vehicle_no exceeds 15 characters");
		if (p.offenceCode().trim().length() > 20)
			return new Rejection(RejectReason.INVALID_VALUE, "offence_code exceeds 20 characters");
		if (p.divisionCode().trim().length() > 20)
			return new Rejection(RejectReason.INVALID_VALUE, "division_code exceeds 20 characters");
		if (p.offenceDesc().length() > 255)
			return new Rejection(RejectReason.INVALID_VALUE, "offence_desc exceeds 255 characters");
		if (p.location() != null && p.location().length() > 255)
			return new Rejection(RejectReason.INVALID_VALUE, "location exceeds 255 characters");
		if (p.ownerName() != null && p.ownerName().length() > 120)
			return new Rejection(RejectReason.INVALID_VALUE, "owner_name exceeds 120 characters");
		if (p.evidenceUrl() != null && p.evidenceUrl().length() > 1000)
			return new Rejection(RejectReason.INVALID_VALUE, "evidence_url exceeds 1000 characters");
		return null;
	}

	private static String firstMissing(PortalChallan p) {
		if (isBlank(p.challanNo()))
			return "challan_no";
		if (isBlank(p.vehicleNo()))
			return "vehicle_no";
//		if (isBlank(p.vehicleType()))
//			return "vehicle_type";
		if (isBlank(p.offenceCode()))
			return "offence_code";
		if (isBlank(p.offenceDesc()))
			return "offence_desc";
		if (p.amountPaise() == null)
			return "amount_paise";
		if (p.issuedAt() == null)
			return "issued_at";
		if (isBlank(p.divisionCode()))
			return "division_code";
		if (isBlank(p.status()))
			return "status";
		if (p.updatedAt() == null)
			return "updated_at";
		return null;
	}

	private Challan toChallan(PortalChallan p, String source) {
		Challan c = new Challan(p.challanNo().trim(), p.vehicleNo().replaceAll("\\s", "").toUpperCase(),
				parseEnum(VehicleType.class, p.vehicleType()), p.offenceCode().trim(), p.offenceDesc(), p.amountPaise(),
				p.issuedAt(), p.divisionCode().trim(), parseEnum(ChallanStatus.class, p.status()), p.updatedAt(), source);
		c.setLocation(p.location());
		c.setOwnerName(p.ownerName());
		c.setOwnerMobile(isBlank(p.ownerMobile()) ? null : p.ownerMobile());
		c.setEvidenceUrl(p.evidenceUrl());
		c.setDueDate(p.dueDate());
		return c;
	}
}
