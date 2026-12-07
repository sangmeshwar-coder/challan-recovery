package com.fortune4.challanrecovery.imports.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HexFormat;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.enums.RejectReason;

final class ImportBatchSupport {

	private static final String INSERT_REJECT_SQL = """
			INSERT INTO rejected_record (sync_run_id, challan_no, vehicle_no, reason_code, reason_detail)
			VALUES (?, ?, ?, ?, ?)
			""";

	private ImportBatchSupport() {
	}

	static void batchInsertRejects(JdbcTemplate jdbc, List<RejectedRecord> batch) {
		if (batch.isEmpty()) {
			return;
		}
		jdbc.batchUpdate(INSERT_REJECT_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				RejectedRecord r = batch.get(i);
				ps.setLong(1, r.getSyncRunId());
				setNullableString(ps, 2, r.getChallanNo());
				setNullableString(ps, 3, r.getVehicleNo());
				ps.setString(4, r.getReasonCode().name());
				setNullableString(ps, 5, r.getReasonDetail());
			}

			@Override
			public int getBatchSize() {
				return batch.size();
			}
		});
	}

	static void updateRunProgress(JdbcTemplate jdbc, Long runId, ImportCounts c, String lastCursor) {
		jdbc.update("""
				UPDATE sync_run
				SET records_received = ?,
				    records_inserted = ?,
				    records_updated = ?,
				    records_unchanged = ?,
				    records_rejected = ?,
				    last_cursor = COALESCE(?, last_cursor),
				    updated_at = now()
				WHERE id = ?
				""", c.received, c.inserted, c.updated, c.unchanged, c.rejected, lastCursor, runId);
	}

	static RejectedRecord buildReject(Long runId, String challanNo, String vehicleNo, RejectReason reason,
			String detail) {
		return new RejectedRecord(runId, truncate(challanNo, 40), truncate(vehicleNo, 15), reason,
				truncate(detail, 255));
	}

	static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
		if (value == null) {
			ps.setNull(index, Types.VARCHAR);
		} else {
			ps.setString(index, value);
		}
	}

	static String truncate(String s, int maxLen) {
		if (s == null) {
			return null;
		}
		return s.length() <= maxLen ? s : s.substring(0, maxLen);
	}

	static String errorMessage(Exception e) {
		return e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage() : e.getClass().getSimpleName();
	}

	static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}

	static <E extends Enum<E>> E parseEnum(Class<E> type, String v) {
		if (v == null || v.isBlank()) {
			return null;
		}
		try {
			return Enum.valueOf(type, v.trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	static StagedFile stageAndVerifyChecksum(MultipartFile file, MultipartFile checksum, String prefix, String suffix)
			throws IOException {
		Path tempFile = Files.createTempFile(prefix, suffix);
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			try (InputStream in = new DigestInputStream(file.getInputStream(), digest);
					OutputStream out = Files.newOutputStream(tempFile)) {
				in.transferTo(out);
			}
			String actualHash = HexFormat.of().formatHex(digest.digest());

			Long expectedRowCount = null;
			if (checksum != null && !checksum.isEmpty()) {
				String[] p = new String(checksum.getBytes(), StandardCharsets.UTF_8).trim().split("\\s+");
				if (!p[0].equalsIgnoreCase(actualHash)) {
					throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "File checksum mismatch");
				}
				if (p.length > 1 && p[1].matches("\\d+")) {
					expectedRowCount = Long.parseLong(p[1]);
				}
			}
			return new StagedFile(tempFile, expectedRowCount);
		} catch (RuntimeException | IOException e) {
			Files.deleteIfExists(tempFile);
			throw e;
		} catch (Exception e) {
			Files.deleteIfExists(tempFile);
			throw new IllegalStateException(e);
		}
	}

	record StagedFile(Path path, Long expectedRowCount) {
	}
}
