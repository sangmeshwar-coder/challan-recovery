package com.fortune4.challanrecovery.imports.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.imports.dto.PortalChallan;
import com.fortune4.challanrecovery.imports.enums.RejectReason;

@Component
public class ChallanCsvParser {

	public record ParseError(String challanNo, String vehicleNo, RejectReason reason, String detail) {
	}
		
	public record Result(List<PortalChallan> rows, List<ParseError> errors) {
		public long total() {
			return rows.size() + errors.size();
		}
	}

	private static final Set<String> REQUIRED_COLUMNS = Set.of("challan_no", "vehicle_no", "vehicle_type",
			"offence_code", "offence_desc", "amount_paise", "issued_at", "division_code", "status", "updated_at");

	public Result parse(InputStream in) throws IOException {
		CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).build();

		List<PortalChallan> rows = new ArrayList<>();
		List<ParseError> errors = new ArrayList<>();

		BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
		reader.mark(1);
		if (reader.read() != '\uFEFF') {
			reader.reset(); // no BOM
		}

		try (CSVParser parser = format.parse(reader)) {
			List<String> missing = REQUIRED_COLUMNS.stream().filter(c -> !parser.getHeaderMap().containsKey(c))
					.sorted().toList();
			if (!missing.isEmpty()) {
				throw new IllegalArgumentException("Missing columns: " + String.join(", ", missing));
			}

			for (CSVRecord r : parser) {
				String challanNo = get(r, "challan_no");
				String vehicleNo = get(r, "vehicle_no");

				Long amount;
				try {
					String a = get(r, "amount_paise");
					amount = a == null ? null : Long.valueOf(a);
				} catch (NumberFormatException e) {
					errors.add(new ParseError(challanNo, vehicleNo, RejectReason.INVALID_AMOUNT,
							"amount_paise is not a number"));
					continue;
				}

				try {
					rows.add(new PortalChallan(challanNo, vehicleNo, get(r, "vehicle_type"), get(r, "offence_code"),
							get(r, "offence_desc"), amount, instant(get(r, "issued_at")), get(r, "location"),
							get(r, "division_code"), get(r, "status"), get(r, "owner_name"), get(r, "owner_mobile"),
							get(r, "evidence_url"), date(get(r, "due_date")), instant(get(r, "updated_at"))));
				} catch (DateTimeParseException e) {
					errors.add(new ParseError(challanNo, vehicleNo, RejectReason.INVALID_VALUE,
							"invalid date/time on row " + r.getRecordNumber()));
				}
			}
		}
		return new Result(rows, errors);
	}

	private static String get(CSVRecord r, String col) {
		if (!r.isMapped(col) || !r.isSet(col)) return null;
		String v = r.get(col);
		return (v == null || v.isBlank()) ? null : v;
	}

	private static java.time.Instant instant(String s) {
		return s == null ? null : OffsetDateTime.parse(s).toInstant();
	}

	private static LocalDate date(String s) {
		return s == null ? null : LocalDate.parse(s);
	}
}