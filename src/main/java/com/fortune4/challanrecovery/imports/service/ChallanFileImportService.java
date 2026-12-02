package com.fortune4.challanrecovery.imports.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.imports.entity.SyncRun;

@Service
public class ChallanFileImportService {

	private static final Pattern NAME = Pattern.compile("^challans_[a-z0-9-]+_\\d{8}_\\d{4}\\.csv$");

	private final ChallanCsvParser parser;
	private final ChallanImportService importService;

	public ChallanFileImportService(ChallanCsvParser parser, ChallanImportService importService) {
		this.parser = parser;
		this.importService = importService;
	}

	public SyncRun importFile(String source, MultipartFile csv, MultipartFile checksum) throws IOException {
		String name = csv.getOriginalFilename() == null ? "" : csv.getOriginalFilename();
		if (!NAME.matcher(name).matches()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"File name must be challans_{source}_{YYYYMMDD}_{HHMM}.csv");
		}
		if (!importService.supports(source)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unknown source: " + source);
		}

		byte[] bytes = csv.getBytes();
		ChallanCsvParser.Result result;
		try {
			result = parser.parse(new ByteArrayInputStream(bytes));
		} catch (IllegalArgumentException e) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", e.getMessage());
		}

		if (checksum != null && !checksum.isEmpty()) {
			// .sha256 content: "<hash>" or "<hash> <rowcount>"
			String[] p = new String(checksum.getBytes(), StandardCharsets.UTF_8).trim().split("\\s+");
			if (!p[0].equalsIgnoreCase(HexFormat.of().formatHex(sha256(bytes)))) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "File checksum mismatch");
			}
			if (p.length > 1 && p[1].matches("\\d+") && Long.parseLong(p[1]) != result.total()) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"Row count mismatch: file has " + result.total() + ", checksum says " + p[1]);
			}
		}
		return importService.runFile(source, result);
	}

	private static byte[] sha256(byte[] b) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(b);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}