package com.fortune4.challanrecovery.imports.service;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.service.ImportBatchSupport.StagedFile;

@Service
public class PaymentFileImportService {

	private static final String SOURCE = "payments";

	private final PaymentFileParser parser;
	private final SyncService syncService;
	private final SyncJobQueue jobQueue;

	public PaymentFileImportService(PaymentFileParser parser, SyncService syncService, SyncJobQueue jobQueue) {
		this.parser = parser;
		this.syncService = syncService;
		this.jobQueue = jobQueue;
	}

	public SyncRun enqueueFileImport(MultipartFile file, MultipartFile checksum) throws IOException {
		String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
		String lower = name.toLowerCase(Locale.ROOT);
		if (file.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Payment file is empty");
		}
		String suffix;
		if (lower.endsWith(".csv")) {
			suffix = ".csv";
		} else if (lower.endsWith(".xlsx")) {
			suffix = ".xlsx";
		} else {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"Payment file must be a .csv or .xlsx Excel workbook");
		}

		StagedFile staged = ImportBatchSupport.stageAndVerifyChecksum(file, checksum, "payment-upload-", suffix);
		try {
			long totalRows;
			try {
				totalRows = parser.validateHeadersAndCount(staged.path());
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
