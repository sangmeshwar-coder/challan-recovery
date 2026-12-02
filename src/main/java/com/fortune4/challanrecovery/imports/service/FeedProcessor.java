package com.fortune4.challanrecovery.imports.service;

import java.time.Instant;

import com.fortune4.challanrecovery.imports.entity.ImportCounts;

public interface FeedProcessor {
	boolean supports(String source);

	void process(String source, Long runId, Instant since, ImportCounts counts);
}
