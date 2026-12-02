package com.fortune4.challanrecovery.imports.controller;

import java.net.URI;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fortune4.challanrecovery.imports.dto.SyncRunResponse;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.service.ChallanImportService;

@RestController
@RequestMapping("/v1/admin/sync")
public class SyncController {

	private final ChallanImportService importService;
	private final TaskExecutor executor;

	public SyncController(ChallanImportService importService,
			@Qualifier("applicationTaskExecutor") TaskExecutor executor) {
		this.importService = importService;
		this.executor = executor;
	}

	@PostMapping("/{source}/runs")
	public ResponseEntity<SyncRunResponse> start(@PathVariable String source) {
		SyncRun run = importService.startRun(source);
		executor.execute(() -> importService.executeRun(run.getId()));
		return ResponseEntity.accepted().location(URI.create("/v1/admin/sync/" + source + "/runs/" + run.getId()))
				.body(SyncRunResponse.from(run));
	}

	@GetMapping("/{source}/runs/{runId}")
	public SyncRunResponse status(@PathVariable String source, @PathVariable Long runId) {
		return SyncRunResponse.from(importService.getRun(source, runId));
	}
}