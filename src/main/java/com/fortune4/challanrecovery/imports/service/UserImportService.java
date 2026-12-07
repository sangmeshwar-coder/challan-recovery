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
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.challan.enums.VehicleType;
import com.fortune4.challanrecovery.imports.dto.PortalUser;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

@Service
public class UserImportService implements FeedProcessor {

	private static final Logger log = LoggerFactory.getLogger(UserImportService.class);
	private static final int FILE_CHUNK = 1000;

	private static final String UPSERT_CITIZEN_SQL = """
			INSERT INTO citizen (
			    user_id, owner_name, mobile, mobile_valid, language,
			    whatsapp_capable, dnd_registered, opted_out, holdout_group
			) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (user_id) DO UPDATE SET
			    owner_name       = COALESCE(EXCLUDED.owner_name, citizen.owner_name),
			    mobile           = COALESCE(EXCLUDED.mobile, citizen.mobile),
			    mobile_valid     = EXCLUDED.mobile_valid,
			    language         = COALESCE(EXCLUDED.language, citizen.language),
			    whatsapp_capable = EXCLUDED.whatsapp_capable,
			    dnd_registered   = EXCLUDED.dnd_registered,
			    opted_out        = citizen.opted_out OR EXCLUDED.opted_out,
			    holdout_group    = COALESCE(citizen.holdout_group, EXCLUDED.holdout_group),
			    updated_at       = now()
			""";

	private static final String UPSERT_VEHICLE_SQL = """
			INSERT INTO vehicle (vehicle_no, user_id, vehicle_type, division_name)
			VALUES (?, ?, ?, ?)
			ON CONFLICT (vehicle_no) DO UPDATE SET
			    vehicle_type  = COALESCE(EXCLUDED.vehicle_type, vehicle.vehicle_type),
			    division_name = COALESCE(EXCLUDED.division_name, vehicle.division_name),
			    updated_at    = now()
			WHERE vehicle.user_id = EXCLUDED.user_id
			""";

	private record CitizenRow(String userId, String ownerName, String mobile, boolean mobileValid, String language,
			boolean whatsappCapable, boolean dndRegistered, boolean optedOut, String holdoutGroup) {
	}

	private record VehicleRow(String vehicleNo, String userId, VehicleType vehicleType, String divisionName) {
	}

	private final SyncRunRepository runs;
	private final TransactionTemplate tx;
	private final JdbcTemplate jdbc;
	private final UserCsvParser csvParser;

	public UserImportService(SyncRunRepository runs, TransactionTemplate tx, JdbcTemplate jdbc,
			UserCsvParser csvParser) {
		this.runs = runs;
		this.tx = tx;
		this.jdbc = jdbc;
		this.csvParser = csvParser;
	}

	@Override
	public boolean supports(String source) {
		return "users".equals(source);
	}

	@Override
	public void process(String source, Long runId, Instant since, ImportCounts counts) {
		throw new IllegalStateException("users is file-upload only");
	}

	public SyncRun executeFileRun(Long runId, Path csvPath) {
		SyncRun run = runs.findById(runId)
				.orElseThrow(() -> new IllegalArgumentException("Sync run not found: " + runId));

		ImportCounts counts = new ImportCounts();
		try (InputStream in = Files.newInputStream(csvPath)) {
			csvParser.parseInChunks(in, FILE_CHUNK, (rows, errors) -> tx.executeWithoutResult(t -> {
				if (!errors.isEmpty()) {
					List<RejectedRecord> parseRejects = new ArrayList<>(errors.size());
					for (var e : errors) {
						parseRejects.add(buildReject(run.getId(), null, e.vehicleNo(), e.reason(),
								formatDetail(e.userId(), e.detail())));
						counts.received++;
						counts.rejected++;
					}
					batchInsertRejects(jdbc, parseRejects);
				}
				if (!rows.isEmpty()) {
					processChunk(run.getId(), rows, counts);
				}
				updateRunProgress(jdbc, run.getId(), counts, null);
			}));
			run.finish(SyncRunStatus.SUCCESS, counts, null);
			log.info("Users import run {} finished: received={}, inserted={}, updated={}, unchanged={}, rejected={}",
					runId, counts.received, counts.inserted, counts.updated, counts.unchanged, counts.rejected);
		} catch (Exception e) {
			log.error("Users file import run {} failed", runId, e);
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

	private void processChunk(Long runId, List<PortalUser> records, ImportCounts c) {
		if (records.isEmpty()) {
			return;
		}

		List<RejectedRecord> rejects = new ArrayList<>();
		List<CitizenRow> validCitizens = new ArrayList<>(records.size());
		List<VehicleRow> validVehicles = new ArrayList<>(records.size());

		for (PortalUser p : records) {
			c.received++;

			String userId = trimOrNull(p.userId());
			String rawVehicleNo = trimOrNull(p.vehicleNo());
			String vehicleNo = normalizeVehicleNo(rawVehicleNo);

			if (isBlank(userId) || isBlank(vehicleNo)) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.MISSING_FIELD,
						formatDetail(userId, "user_id and vehicle_no are required")));
				c.rejected++;
				continue;
			}
			if (userId.length() > 20) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "user_id exceeds 20 chars")));
				c.rejected++;
				continue;
			}
			if (vehicleNo.length() > 15) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "vehicle_no exceeds 15 chars")));
				c.rejected++;
				continue;
			}

			String ownerName = trimOrNull(p.ownerName());
			if (ownerName != null && ownerName.length() > 120) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "owner_name exceeds 120 chars")));
				c.rejected++;
				continue;
			}

			String mobile = normalizeMobile(p.mobile());
			if (mobile != null && mobile.length() > 15) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "mobile exceeds 15 chars (" + maskMobile(mobile) + ")")));
				c.rejected++;
				continue;
			}

			String language = trimOrNull(p.language());
			if (language != null && language.length() > 30) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "language exceeds 30 chars")));
				c.rejected++;
				continue;
			}

			String holdoutGroup = trimOrNull(p.holdoutGroup());
			if (holdoutGroup != null && holdoutGroup.length() > 30) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "holdout_group exceeds 30 chars")));
				c.rejected++;
				continue;
			}

			String division = trimOrNull(p.division());
			if (division != null && division.length() > 100) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "division exceeds 100 chars")));
				c.rejected++;
				continue;
			}

			VehicleType vehicleType = null;
			if (!isBlank(p.vehicleType())) {
				vehicleType = normalizeVehicleType(p.vehicleType());
				if (vehicleType == null) {
					rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
							formatDetail(userId, "unknown vehicle_type: " + p.vehicleType())));
					c.rejected++;
					continue;
				}
			}

			Boolean mobileValid = parseYesNo(p.mobileValid());
			Boolean whatsappCapable = parseYesNo(p.whatsappCapable());
			Boolean dndRegistered = parseYesNo(p.dndRegistered());
			Boolean optedOut = parseYesNo(p.optedOut());
			if (mobileValid == null || whatsappCapable == null || dndRegistered == null || optedOut == null) {
				rejects.add(buildReject(runId, null, vehicleNo, RejectReason.INVALID_VALUE,
						formatDetail(userId, "invalid Yes/No flag (mobile_valid=" + p.mobileValid()
								+ ", whatsapp_capable=" + p.whatsappCapable()
								+ ", dnd_registered=" + p.dndRegistered()
								+ ", opted_out=" + p.optedOut() + ")")));
				c.rejected++;
				continue;
			}

			validCitizens.add(new CitizenRow(userId, ownerName, mobile, mobileValid, language, whatsappCapable,
					dndRegistered, optedOut, holdoutGroup));
			validVehicles.add(new VehicleRow(vehicleNo, userId, vehicleType, division));
		}

		if (!validVehicles.isEmpty()) {
			List<String> vehicleNos = validVehicles.stream().map(VehicleRow::vehicleNo).distinct().toList();
			List<String> userIds = validCitizens.stream().map(CitizenRow::userId).distinct().toList();

			Map<String, VehicleRow> existingVehicles = fetchExistingVehicles(vehicleNos);
			Map<String, CitizenRow> existingCitizens = fetchExistingCitizens(userIds);

			Map<String, String> chunkVehicleOwners = new HashMap<>();
			Map<String, CitizenRow> dedupCitizens = new LinkedHashMap<>();
			Map<String, VehicleRow> dedupVehicles = new LinkedHashMap<>();

			for (int i = 0; i < validVehicles.size(); i++) {
				VehicleRow vr = validVehicles.get(i);
				CitizenRow cr = validCitizens.get(i);

				VehicleRow dbExisting = existingVehicles.get(vr.vehicleNo());
				String chunkOwner = chunkVehicleOwners.get(vr.vehicleNo());
				String owner = dbExisting != null ? dbExisting.userId() : chunkOwner;

				if (owner != null && !owner.equals(vr.userId())) {
					rejects.add(buildReject(runId, null, vr.vehicleNo(), RejectReason.CONFLICTING_OWNER,
							formatDetail(vr.userId(), "vehicle already owned by " + owner)));
					c.rejected++;
					continue;
				}

				chunkVehicleOwners.putIfAbsent(vr.vehicleNo(), vr.userId());
				dedupCitizens.put(cr.userId(), cr);
				dedupVehicles.put(vr.vehicleNo(), vr);
			}

			if (!dedupCitizens.isEmpty()) {
				batchUpsertCitizens(new ArrayList<>(dedupCitizens.values()));
			}
			if (!dedupVehicles.isEmpty()) {
				batchUpsertVehicles(new ArrayList<>(dedupVehicles.values()));
			}

			Set<String> changedCitizens = new HashSet<>();
			for (CitizenRow incoming : dedupCitizens.values()) {
				CitizenRow existing = existingCitizens.get(incoming.userId());
				if (existing != null && citizenChanged(existing, incoming)) {
					changedCitizens.add(incoming.userId());
				}
			}

			for (VehicleRow incoming : dedupVehicles.values()) {
				VehicleRow existing = existingVehicles.get(incoming.vehicleNo());
				if (existing == null) {
					c.inserted++;
				} else if (vehicleChanged(existing, incoming) || changedCitizens.contains(incoming.userId())) {
					c.updated++;
				} else {
					c.unchanged++;
				}
			}
		}

		batchInsertRejects(jdbc, rejects);
	}

	private static boolean citizenChanged(CitizenRow existing, CitizenRow incoming) {
		String effectiveOwnerName = incoming.ownerName() != null ? incoming.ownerName() : existing.ownerName();
		String effectiveMobile = incoming.mobile() != null ? incoming.mobile() : existing.mobile();
		String effectiveLanguage = incoming.language() != null ? incoming.language() : existing.language();
		boolean effectiveOptedOut = existing.optedOut() || incoming.optedOut();
		String effectiveHoldout = existing.holdoutGroup() != null ? existing.holdoutGroup() : incoming.holdoutGroup();

		return !Objects.equals(existing.ownerName(), effectiveOwnerName)
				|| !Objects.equals(existing.mobile(), effectiveMobile)
				|| existing.mobileValid() != incoming.mobileValid()
				|| !Objects.equals(existing.language(), effectiveLanguage)
				|| existing.whatsappCapable() != incoming.whatsappCapable()
				|| existing.dndRegistered() != incoming.dndRegistered()
				|| existing.optedOut() != effectiveOptedOut
				|| !Objects.equals(existing.holdoutGroup(), effectiveHoldout);
	}

	private static boolean vehicleChanged(VehicleRow existing, VehicleRow incoming) {
		VehicleType effectiveType = incoming.vehicleType() != null ? incoming.vehicleType() : existing.vehicleType();
		String effectiveDivision = incoming.divisionName() != null ? incoming.divisionName() : existing.divisionName();

		return !Objects.equals(existing.vehicleType(), effectiveType)
				|| !Objects.equals(existing.divisionName(), effectiveDivision);
	}

	private Map<String, CitizenRow> fetchExistingCitizens(List<String> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		Map<String, CitizenRow> map = new HashMap<>(userIds.size() * 2);
		jdbc.query(con -> {
			PreparedStatement ps = con.prepareStatement("""
					SELECT user_id, owner_name, mobile, mobile_valid, language,
					       whatsapp_capable, dnd_registered, opted_out, holdout_group
					FROM citizen WHERE user_id = ANY (?)
					""");
			Array arr = con.createArrayOf("text", userIds.toArray(String[]::new));
			ps.setArray(1, arr);
			return ps;
		}, rs -> {
			CitizenRow row = new CitizenRow(
					rs.getString("user_id"),
					rs.getString("owner_name"),
					rs.getString("mobile"),
					rs.getBoolean("mobile_valid"),
					rs.getString("language"),
					rs.getBoolean("whatsapp_capable"),
					rs.getBoolean("dnd_registered"),
					rs.getBoolean("opted_out"),
					rs.getString("holdout_group"));
			map.put(row.userId(), row);
		});
		return map;
	}

	private Map<String, VehicleRow> fetchExistingVehicles(List<String> vehicleNos) {
		if (vehicleNos.isEmpty()) {
			return Map.of();
		}
		Map<String, VehicleRow> map = new HashMap<>(vehicleNos.size() * 2);
		jdbc.query(con -> {
			PreparedStatement ps = con.prepareStatement("""
					SELECT vehicle_no, user_id, vehicle_type, division_name
					FROM vehicle WHERE vehicle_no = ANY (?)
					""");
			Array arr = con.createArrayOf("text", vehicleNos.toArray(String[]::new));
			ps.setArray(1, arr);
			return ps;
		}, rs -> {
			String vt = rs.getString("vehicle_type");
			VehicleRow row = new VehicleRow(
					rs.getString("vehicle_no"),
					rs.getString("user_id"),
					vt == null ? null : VehicleType.valueOf(vt),
					rs.getString("division_name"));
			map.put(row.vehicleNo(), row);
		});
		return map;
	}

	private void batchUpsertCitizens(List<CitizenRow> batch) {
		jdbc.batchUpdate(UPSERT_CITIZEN_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				CitizenRow c = batch.get(i);
				ps.setString(1, c.userId());
				setNullableString(ps, 2, c.ownerName());
				setNullableString(ps, 3, c.mobile());
				ps.setBoolean(4, c.mobileValid());
				setNullableString(ps, 5, c.language());
				ps.setBoolean(6, c.whatsappCapable());
				ps.setBoolean(7, c.dndRegistered());
				ps.setBoolean(8, c.optedOut());
				setNullableString(ps, 9, c.holdoutGroup());
			}

			@Override
			public int getBatchSize() {
				return batch.size();
			}
		});
	}

	private void batchUpsertVehicles(List<VehicleRow> batch) {
		jdbc.batchUpdate(UPSERT_VEHICLE_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				VehicleRow v = batch.get(i);
				ps.setString(1, v.vehicleNo());
				ps.setString(2, v.userId());
				setNullableString(ps, 3, v.vehicleType() == null ? null : v.vehicleType().name());
				setNullableString(ps, 4, v.divisionName());
			}

			@Override
			public int getBatchSize() {
				return batch.size();
			}
		});
	}

	private static String normalizeVehicleNo(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
		return s.isEmpty() ? null : s;
	}

	private static String normalizeMobile(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.trim();
		if (s.endsWith(".0")) {
			s = s.substring(0, s.length() - 2);
		}
		return s.isEmpty() ? null : s;
	}

	private static VehicleType normalizeVehicleType(String raw) {
		String normalized = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
		return switch (normalized) {
		case "AUTO_RICKSHAW", "AUTORICKSHAW", "THREE_WHEELER", "3_WHEELER" -> VehicleType.AUTO;
		case "GOODS_VEHICLE", "GOODS", "COMMERCIAL", "TEMPO" -> VehicleType.LMV_COMMERCIAL;
		case "HEAVY_VEHICLE", "TRUCK", "BUS" -> VehicleType.HMV;
		default -> parseEnum(VehicleType.class, normalized);
		};
	}

	private static Boolean parseYesNo(String raw) {
		if (isBlank(raw)) {
			return Boolean.FALSE;
		}
		String lower = raw.trim().toLowerCase(Locale.ROOT);
		if (lower.startsWith("yes")) {
			return Boolean.TRUE;
		}
		if (lower.startsWith("no")) {
			return Boolean.FALSE;
		}
		return switch (lower) {
		case "y", "true", "1" -> Boolean.TRUE;
		case "n", "false", "0", "na", "n/a", "-", "unknown", "null" -> Boolean.FALSE;
		default -> null;
		};
	}

	private static String trimOrNull(String s) {
		if (s == null) {
			return null;
		}
		String t = s.trim();
		return t.isEmpty() ? null : t;
	}

	private static String formatDetail(String userId, String detail) {
		return "user_id=" + (userId == null ? "" : userId) + ": " + detail;
	}

	private static String maskMobile(String mobile) {
		if (mobile == null || mobile.length() <= 4) {
			return "****";
		}
		return mobile.substring(0, 2) + "X".repeat(mobile.length() - 4) + mobile.substring(mobile.length() - 2);
	}
}
