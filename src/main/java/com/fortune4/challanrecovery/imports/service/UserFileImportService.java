package com.fortune4.challanrecovery.imports.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.service.ImportBatchSupport.StagedFile;

@Service
public class UserFileImportService {

	private static final String SOURCE = "users";

	private final UserCsvParser parser;
	private final SyncService syncService;
	private final SyncJobQueue jobQueue;

	public UserFileImportService(UserCsvParser parser, SyncService syncService, SyncJobQueue jobQueue) {
		this.parser = parser;
		this.syncService = syncService;
		this.jobQueue = jobQueue;
	}

	public SyncRun enqueueFileImport(MultipartFile csv, MultipartFile checksum) throws IOException {
		if (csv == null || csv.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Users file is empty");
		}
		String name = csv.getOriginalFilename() == null ? "" : csv.getOriginalFilename().trim();
		if (!name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Users file must be a .csv file");
		}

		StagedFile staged = ImportBatchSupport.stageAndVerifyChecksum(csv, checksum, "users-upload-", ".csv");
		try {
			long totalRows;
			try (InputStream in = Files.newInputStream(staged.path())) {
				totalRows = parser.validateHeadersAndCount(in);
			} catch (IllegalArgumentException e) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
			}
			if (staged.expectedRowCount() != null && staged.expectedRowCount() != totalRows) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"Row count mismatch: file has " + totalRows + ", checksum says " + staged.expectedRowCount());
			}

			SyncRun run = syncService.startRun(SOURCE);
			jobQueue.enqueueFileImport(run.getId(), SOURCE, staged.path());
			return run;
		} catch (RuntimeException | IOException e) {
			Files.deleteIfExists(staged.path());
			throw e;
		}
	}
}
