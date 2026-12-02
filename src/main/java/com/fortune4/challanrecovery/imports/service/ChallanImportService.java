package com.fortune4.challanrecovery.imports.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.challan.entity.Challan;
import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.enums.VehicleType;
import com.fortune4.challanrecovery.challan.repository.ChallanRepository;
import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.client.ChallanPortalClient;
import com.fortune4.challanrecovery.imports.dto.PortalChallan;
import com.fortune4.challanrecovery.imports.dto.PortalPage;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

@Service
public class ChallanImportService implements FeedProcessor {

	private static final Duration OVERLAP = Duration.ofMinutes(5);

	private record Rejection(RejectReason reason, String detail) {
	}

	private final ChallanPortalClient client;
	private final ChallanRepository challans;
	private final SyncRunRepository runs;
	private final RejectedRecordRepository rejects;
	private final TransactionTemplate tx;

	public ChallanImportService(ChallanPortalClient client, ChallanRepository challans, SyncRunRepository runs,
			RejectedRecordRepository rejects, TransactionTemplate tx) {
		this.client = client;
		this.challans = challans;
		this.runs = runs;
		this.rejects = rejects;
		this.tx = tx;
	}

	private static final Set<String> SOURCES = Set.of("echallan", "state_portal");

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

			tx.executeWithoutResult(transaction -> {
				processPage(runId, source, page.data(), counts);
			});

			cursor = page.hasMore() ? page.nextCursor() : null;

			if (page.hasMore() && cursor == null) {
				throw new IllegalStateException("API says more pages are available but nextCursor is null");
			}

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
			run.finish(SyncRunStatus.FAILED, counts, e.getMessage());
		}

		SyncRun savedRun = runs.save(run);

		return savedRun;
	}

	public SyncRun runImport(String source) {
		return executeRun(startRun(source).getId());
	}

	private static final int FILE_CHUNK = 1000;

	public SyncRun runFile(String source, ChallanCsvParser.Result file) {
		SyncRun run = startRun(source);
		ImportCounts counts = new ImportCounts();
		try {
			tx.executeWithoutResult(t -> {
				for (var e : file.errors()) {
					rejects.save(new RejectedRecord(run.getId(), e.challanNo(), e.vehicleNo(), e.reason(), e.detail()));
					counts.received++;
					counts.rejected++;
				}
			});

			List<PortalChallan> rows = file.rows();
			for (int i = 0; i < rows.size(); i += FILE_CHUNK) {
				List<PortalChallan> chunk = rows.subList(i, Math.min(i + FILE_CHUNK, rows.size()));
				tx.executeWithoutResult(t -> processPage(run.getId(), source, chunk, counts));
			}
			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			run.finish(SyncRunStatus.FAILED, counts, e.getMessage());
		}
		return runs.save(run);
	}

	public SyncRun getRun(String source, Long runId) {
		return runs.findById(runId).filter(r -> r.getSource().equals(source))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such run."));
	}

	private void processPage(Long runId, String source, List<PortalChallan> records, ImportCounts c) {
		for (PortalChallan p : records) {
			c.received++;

			try {
				Rejection rej = validate(p);

				if (rej != null) {

					rejects.save(new RejectedRecord(runId, p.challanNo(), p.vehicleNo(), rej.reason(), rej.detail()));
					c.rejected++;

					continue;
				}

				Challan incoming = toChallan(p, source);

				Optional<Challan> existing = challans.findByChallanNo(incoming.getChallanNo());

				if (existing.isEmpty()) {
					challans.save(incoming);
					c.inserted++;

				} else {

					Challan existingChallan = existing.get();

					Instant incomingUpdatedAt = incoming.getPortalUpdatedAt();
					Instant existingUpdatedAt = existingChallan.getPortalUpdatedAt();

					if (incomingUpdatedAt != null
							&& (existingUpdatedAt == null || incomingUpdatedAt.isAfter(existingUpdatedAt))) {

						existingChallan.copyPortalFieldsFrom(incoming);
						challans.save(existingChallan);
						c.updated++;

					} else {

						c.unchanged++;
					}
				}

			} catch (Exception e) {

				throw e;
			}
		}
	}

	private Rejection validate(PortalChallan p) {
		String missing = firstMissing(p);
		if (missing != null)
			return new Rejection(RejectReason.MISSING_FIELD, missing + " is missing");
		if (p.amountPaise() <= 0)
			return new Rejection(RejectReason.INVALID_AMOUNT, "amount must be above zero");
		if (parseEnum(VehicleType.class, p.vehicleType()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown vehicle_type " + p.vehicleType());
		if (parseEnum(ChallanStatus.class, p.status()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown status " + p.status());
		if (p.ownerMobile() != null && !p.ownerMobile().isBlank() && !p.ownerMobile().matches("\\d{10}"))
			return new Rejection(RejectReason.INVALID_MOBILE, "owner_mobile is not 10 digits");
		return null;
	}

	private static String firstMissing(PortalChallan p) {
		if (isBlank(p.challanNo()))
			return "challan_no";
		if (isBlank(p.vehicleNo()))
			return "vehicle_no";
		if (isBlank(p.vehicleType()))
			return "vehicle_type";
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
				parseEnum(VehicleType.class, p.vehicleType()), p.offenceCode(), p.offenceDesc(), p.amountPaise(),
				p.issuedAt(), p.divisionCode(), parseEnum(ChallanStatus.class, p.status()), p.updatedAt(), source);
		c.setLocation(p.location());
		c.setOwnerName(p.ownerName());
		c.setOwnerMobile(isBlank(p.ownerMobile()) ? null : p.ownerMobile());
		c.setEvidenceUrl(p.evidenceUrl());
		c.setDueDate(p.dueDate());
		return c;
	}

	private static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}

	private static <E extends Enum<E>> E parseEnum(Class<E> type, String v) {
		try {
			return Enum.valueOf(type, v.trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			return null;
		}
	}
}
