package com.fortune4.challanrecovery.imports.controller;

import java.net.URI;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fortune4.challanrecovery.imports.dto.SyncRunResponse;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.service.SyncJobQueue;
import com.fortune4.challanrecovery.imports.service.SyncService;

@RestController
@RequestMapping("/v1/admin/sync")
public class SyncController {

	private final SyncService syncService;
	private final SyncJobQueue jobQueue;

	public SyncController(SyncService syncService, SyncJobQueue jobQueue) {
		this.syncService = syncService;
		this.jobQueue = jobQueue;
	}

	@PostMapping("/{source}/runs")
	public ResponseEntity<SyncRunResponse> start(@PathVariable String source) {
		SyncRun run = syncService.startRun(source);
		jobQueue.enqueueApiSync(run.getId(), source);
		return ResponseEntity.accepted().location(URI.create("/v1/admin/sync/" + source + "/runs/" + run.getId()))
				.body(SyncRunResponse.from(run));
	}

	@GetMapping("/{source}/runs/{runId}")
	public SyncRunResponse status(@PathVariable String source, @PathVariable Long runId) {
		return SyncRunResponse.from(syncService.getRun(source, runId));
	}
}
