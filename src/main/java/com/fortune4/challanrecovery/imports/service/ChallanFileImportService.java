package com.fortune4.challanrecovery.imports.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.service.ImportBatchSupport.StagedFile;

@Service
public class ChallanFileImportService {

	private static final Pattern NAME = Pattern.compile("^challans_[a-z0-9-]+_\\d{8}_\\d{4}\\.csv$");

	private final ChallanCsvParser parser;
	private final ChallanImportService importService;
	private final SyncJobQueue jobQueue;

	public ChallanFileImportService(ChallanCsvParser parser, ChallanImportService importService,
			SyncJobQueue jobQueue) {
		this.parser = parser;
		this.importService = importService;
		this.jobQueue = jobQueue;
	}

	public SyncRun importFile(String source, MultipartFile csv, MultipartFile checksum) throws IOException {
		Path tempFile = validateAndStageFile(source, csv, checksum);
		SyncRun run = importService.startRun(source);
		return importService.executeFileRun(run.getId(), source, tempFile);
	}

	public SyncRun enqueueFileImport(String source, MultipartFile csv, MultipartFile checksum) throws IOException {
		Path tempFile = validateAndStageFile(source, csv, checksum);
		try {
			SyncRun run = importService.startRun(source);
			jobQueue.enqueueFileImport(run.getId(), source, tempFile);
			return run;
		} catch (RuntimeException e) {
			Files.deleteIfExists(tempFile);
			throw e;
		}
	}

	private Path validateAndStageFile(String source, MultipartFile csv, MultipartFile checksum) throws IOException {
		String name = csv.getOriginalFilename() == null ? "" : csv.getOriginalFilename();
		if (!NAME.matcher(name).matches()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"File name must be challans_{source}_{YYYYMMDD}_{HHMM}.csv");
		}
		if (!importService.supports(source)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unknown source: " + source);
		}

		StagedFile staged = ImportBatchSupport.stageAndVerifyChecksum(csv, checksum, "challan-upload-", ".csv");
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

			return staged.path();
		} catch (RuntimeException | IOException e) {
			Files.deleteIfExists(staged.path());
			throw e;
		}
	}
}
