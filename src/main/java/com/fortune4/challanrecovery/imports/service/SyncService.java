package com.fortune4.challanrecovery.imports.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

@Service
public class SyncService {

	private static final Logger log = LoggerFactory.getLogger(SyncService.class);
	private static final Duration OVERLAP = Duration.ofMinutes(5);

	private final List<FeedProcessor> processors;
	private final SyncRunRepository runs;

	public SyncService(List<FeedProcessor> processors, SyncRunRepository runs) {
		this.processors = processors;
		this.runs = runs;
	}

	private FeedProcessor processorFor(String source) {
		return processors.stream().filter(p -> p.supports(source)).findFirst().orElseThrow(
				() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unknown source: " + source));
	}

	private ApiException inProgress(String source) {
		return new ApiException(HttpStatus.CONFLICT, "RUN_IN_PROGRESS", "A run is already in progress for " + source);
	}

	public SyncRun startRun(String source) {
		processorFor(source);
		if (runs.existsBySourceAndStatus(source, SyncRunStatus.RUNNING))
			throw inProgress(source);
		try {
			return runs.saveAndFlush(SyncRun.start(source));
		} catch (DataIntegrityViolationException e) {
			throw inProgress(source);
		}
	}

	public SyncRun executeRun(Long runId) {
		SyncRun run = runs.findById(runId).orElseThrow();
		String source = run.getSource();
		ImportCounts counts = new ImportCounts();
		try {
			Instant since = runs.findFirstBySourceAndStatusOrderByStartedAtDesc(source, SyncRunStatus.SUCCESS)
					.map(r -> r.getStartedAt().minus(OVERLAP)).orElse(null);
			processorFor(source).process(source, run.getId(), since, counts);
			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			log.error("Import failed for source {}", source, e);
			run.finish(SyncRunStatus.FAILED, counts, ImportBatchSupport.errorMessage(e));
		}
		return runs.save(run);
	}

	public SyncRun runImport(String source) {
		return executeRun(startRun(source).getId());
	}

	public SyncRun getRun(String source, Long runId) {
		return runs.findById(runId).filter(r -> r.getSource().equals(source))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such run."));
	}
}
