package com.fortune4.challanrecovery.imports.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;

@Service
public class SyncJobQueue {

	private static final Logger log = LoggerFactory.getLogger(SyncJobQueue.class);

	public enum JobType {
		API_SYNC, FILE_IMPORT
	}

	private record QueuedJob(long id, long syncRunId, String source, JobType jobType, String filePath) {
	}

	private final SyncService syncService;
	private final ChallanImportService importService;
	private final PaymentImportService paymentImportService;
	private final UserImportService userImportService;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate tx;
	private final TaskExecutor executor;

	public SyncJobQueue(SyncService syncService, ChallanImportService importService,
			PaymentImportService paymentImportService, UserImportService userImportService, JdbcTemplate jdbc,
			TransactionTemplate tx, @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
		this.syncService = syncService;
		this.importService = importService;
		this.paymentImportService = paymentImportService;
		this.userImportService = userImportService;
		this.jdbc = jdbc;
		this.tx = tx;
		this.executor = executor;
	}

	public Long enqueueApiSync(Long syncRunId, String source) {
		Long jobId = insertJob(syncRunId, source, JobType.API_SYNC, null);
		executor.execute(this::drainQueue);
		return jobId;
	}

	public Long enqueueFileImport(Long syncRunId, String source, Path csvPath) {
		Long jobId = insertJob(syncRunId, source, JobType.FILE_IMPORT, csvPath.toAbsolutePath().toString());
		executor.execute(this::drainQueue);
		return jobId;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void recoverOnStartup() {
		Integer queuedCount = tx.execute(status -> {
			int failedJobs = jdbc.update("""
					UPDATE sync_job
					SET status = 'FAILED',
					    last_error = 'Interrupted by application restart',
					    finished_at = now()
					WHERE status = 'RUNNING'
					""");

			int failedRuns = jdbc.update("""
					UPDATE sync_run r
					SET status = 'FAILED',
					    error_message = 'Interrupted by application restart',
					    finished_at = now(),
					    updated_at = now()
					WHERE r.status = 'RUNNING'
					  AND NOT EXISTS (
					      SELECT 1 FROM sync_job j
					      WHERE j.sync_run_id = r.id AND j.status = 'QUEUED'
					  )
					""");

			if (failedJobs > 0 || failedRuns > 0) {
				log.warn("Recovered stale sync state on startup (failedJobs={}, failedRuns={})", failedJobs,
						failedRuns);
			}

			return jdbc.queryForObject("SELECT COUNT(*) FROM sync_job WHERE status = 'QUEUED'", Integer.class);
		});

		if (queuedCount != null && queuedCount > 0) {
			log.info("Resuming {} queued sync job(s) after startup", queuedCount);
			for (int i = 0; i < Math.min(queuedCount, 4); i++) {
				executor.execute(this::drainQueue);
			}
		}
	}

	public void drainQueue() {
		while (true) {
			Optional<QueuedJob> next = claimNextJob();
			if (next.isEmpty()) {
				return;
			}
			executeJob(next.get());
		}
	}

	private Long insertJob(Long syncRunId, String source, JobType jobType, String filePath) {
		return jdbc.queryForObject("""
				INSERT INTO sync_job (sync_run_id, source, job_type, file_path, status)
				VALUES (?, ?, ?, ?, 'QUEUED')
				RETURNING id
				""", Long.class, syncRunId, source, jobType.name(), filePath);
	}

	private Optional<QueuedJob> claimNextJob() {
		return tx.execute(status -> {
			List<QueuedJob> rows = jdbc.query("""
					UPDATE sync_job
					SET status = 'RUNNING',
					    attempts = attempts + 1,
					    started_at = now()
					WHERE id = (
					    SELECT id FROM sync_job
					    WHERE status = 'QUEUED'
					    ORDER BY created_at, id
					    FOR UPDATE SKIP LOCKED
					    LIMIT 1
					)
					RETURNING id, sync_run_id, source, job_type, file_path
					""", (rs, rowNum) -> new QueuedJob(rs.getLong("id"), rs.getLong("sync_run_id"),
					rs.getString("source"), JobType.valueOf(rs.getString("job_type")), rs.getString("file_path")));
			return rows.stream().findFirst();
		});
	}

	private void executeJob(QueuedJob job) {
		try {
			SyncRun run = switch (job.jobType()) {
			case API_SYNC -> syncService.executeRun(job.syncRunId());
			case FILE_IMPORT -> switch (job.source()) {
			case "payments" -> paymentImportService.executeFileRun(job.syncRunId(), Path.of(job.filePath()));
			case "users" -> userImportService.executeFileRun(job.syncRunId(), Path.of(job.filePath()));
			default -> importService.executeFileRun(job.syncRunId(), job.source(), Path.of(job.filePath()));
			};
			};

			if (run.getStatus() == SyncRunStatus.SUCCESS) {
				markJobCompleted(job.id());
			} else {
				markJobFailed(job.id(), run.getErrorMessage());
			}
		} catch (Exception e) {
			log.error("Queued sync job {} (run={}, source={}) failed unexpectedly", job.id(), job.syncRunId(),
					job.source(), e);
			markJobFailed(job.id(), e.getMessage());
			markRunFailedIfStillRunning(job.syncRunId(), e.getMessage());
		}
	}

	private void markJobCompleted(long jobId) {
		jdbc.update("""
				UPDATE sync_job
				SET status = 'COMPLETED',
				    finished_at = now()
				WHERE id = ?
				""", jobId);
	}

	private void markJobFailed(long jobId, String error) {
		String msg = truncateError(error);
		jdbc.update("""
				UPDATE sync_job
				SET status = 'FAILED',
				    last_error = ?,
				    finished_at = now()
				WHERE id = ?
				""", msg, jobId);
	}

	private void markRunFailedIfStillRunning(long syncRunId, String error) {
		jdbc.update("""
				UPDATE sync_run
				SET status = 'FAILED',
				    error_message = COALESCE(error_message, ?),
				    finished_at = COALESCE(finished_at, now()),
				    updated_at = now()
				WHERE id = ? AND status = 'RUNNING'
				""", truncateError(error), syncRunId);
	}

	private static String truncateError(String error) {
		if (error == null || error.isBlank()) {
			return "Sync job failed";
		}
		return error.length() <= 1000 ? error : error.substring(0, 1000);
	}
}
