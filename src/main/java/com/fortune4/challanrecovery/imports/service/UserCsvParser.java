package com.fortune4.challanrecovery.imports.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.imports.dto.PortalUser;
import com.fortune4.challanrecovery.imports.enums.RejectReason;

@Component
public class UserCsvParser {

	public record ParseError(String userId, String vehicleNo, RejectReason reason, String detail) {
	}

	private static final Set<String> REQUIRED_COLUMNS = Set.of("user_id", "vehicle_no");

	/**
	 * Validates required CSV headers and streams records in bounded chunks.
	 */
	public long parseInChunks(InputStream in, int chunkSize,
			BiConsumer<List<PortalUser>, List<ParseError>> chunkConsumer) throws IOException {
		int effectiveChunkSize = Math.max(1, chunkSize);
		CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true)
				.setIgnoreHeaderCase(true).build();

		List<PortalUser> rows = new ArrayList<>(effectiveChunkSize);
		List<ParseError> errors = new ArrayList<>();
		long totalRecords = 0;

		BufferedReader reader = utf8BomSafeReader(in);

		try (CSVParser parser = format.parse(reader)) {
			validateHeaders(parser);

			for (CSVRecord r : parser) {
				totalRecords++;
				rows.add(new PortalUser(
						get(r, "user_id"),
						get(r, "owner_name"),
						get(r, "mobile"),
						get(r, "mobile_valid"),
						get(r, "language"),
						get(r, "whatsapp_capable"),
						get(r, "dnd_registered"),
						get(r, "opted_out"),
						get(r, "holdout_group"),
						get(r, "division"),
						get(r, "vehicle_no"),
						get(r, "vehicle_type")));

				if (rows.size() + errors.size() >= effectiveChunkSize) {
					chunkConsumer.accept(rows, errors);
					rows = new ArrayList<>(effectiveChunkSize);
					errors = new ArrayList<>();
				}
			}
		}

		if (!rows.isEmpty() || !errors.isEmpty()) {
			chunkConsumer.accept(rows, errors);
		}

		return totalRecords;
	}

	public long validateHeadersAndCount(InputStream in) throws IOException {
		CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true)
				.setIgnoreHeaderCase(true).build();
		BufferedReader reader = utf8BomSafeReader(in);
		try (CSVParser parser = format.parse(reader)) {
			validateHeaders(parser);
			long count = 0;
			for (@SuppressWarnings("unused") CSVRecord ignored : parser) {
				count++;
			}
			return count;
		}
	}

	private static BufferedReader utf8BomSafeReader(InputStream in) throws IOException {
		BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
		reader.mark(1);
		if (reader.read() != '\uFEFF') {
			reader.reset();
		}
		return reader;
	}

	private static void validateHeaders(CSVParser parser) {
		Set<String> headers = parser.getHeaderMap().keySet().stream()
				.map(h -> h == null ? "" : h.trim().toLowerCase(Locale.ROOT))
				.collect(java.util.stream.Collectors.toSet());
		List<String> missing = REQUIRED_COLUMNS.stream().filter(c -> !headers.contains(c)).sorted().toList();
		if (!missing.isEmpty()) {
			throw new IllegalArgumentException("Missing columns: " + String.join(", ", missing));
		}
	}

	private static String get(CSVRecord r, String col) {
		if (!r.isMapped(col)) {
			return null;
		}
		String v = r.get(col);
		return v == null || v.isBlank() ? null : v.trim();
	}
}
