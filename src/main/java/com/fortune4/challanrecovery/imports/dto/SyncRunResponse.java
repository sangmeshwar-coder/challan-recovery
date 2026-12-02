package com.fortune4.challanrecovery.imports.dto;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;

public record SyncRunResponse(Long runId, String source, SyncRunStatus status, OffsetDateTime startedAt,
		OffsetDateTime finishedAt, int recordsReceived, int recordsInserted, int recordsUpdated, int recordsUnchanged,
		int recordsRejected, String errorMessage) {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	public static SyncRunResponse from(SyncRun r) {
		return new SyncRunResponse(r.getId(), r.getSource(), r.getStatus(), ist(r.getStartedAt()),
				ist(r.getFinishedAt()), r.getRecordsReceived(), r.getRecordsInserted(), r.getRecordsUpdated(),
				r.getRecordsUnchanged(), r.getRecordsRejected(), r.getErrorMessage());
	}

	private static OffsetDateTime ist(Instant i) {
		return i == null ? null : i.atZone(IST).toOffsetDateTime();
	}
}