package com.fortune4.challanrecovery.imports.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.imports.dto.PortalPayment;
import com.fortune4.challanrecovery.imports.enums.RejectReason;

@Component
public class PaymentFileParser {

	public record ParseError(String challanNo, RejectReason reason, String detail) {
	}

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final DateTimeFormatter SPACE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final DateTimeFormatter SPACE_TS_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
	private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);

	public long validateHeadersAndCount(Path filePath) throws IOException {
		return parseInChunks(filePath, 4096, (rows, errors) -> {
		});
	}

	public long parseInChunks(Path filePath, int chunkSize,
			BiConsumer<List<PortalPayment>, List<ParseError>> chunkConsumer) throws IOException {
		String lower = filePath.getFileName().toString().toLowerCase(Locale.ROOT);
		if (lower.endsWith(".xlsx")) {
			return parseXlsxInChunks(filePath, chunkSize, chunkConsumer);
		}
		return parseCsvInChunks(filePath, chunkSize, chunkConsumer);
	}

	private long parseCsvInChunks(Path filePath, int chunkSize,
			BiConsumer<List<PortalPayment>, List<ParseError>> chunkConsumer) throws IOException {
		int effectiveChunkSize = Math.max(1, chunkSize);
		CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setTrim(true).build();

		List<PortalPayment> rows = new ArrayList<>(effectiveChunkSize);
		List<ParseError> errors = new ArrayList<>();
		long totalRecords = 0;

		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(Files.newInputStream(filePath), StandardCharsets.UTF_8))) {
			reader.mark(1);
			if (reader.read() != '\uFEFF') {
				reader.reset();
			}

			try (CSVParser parser = format.parse(reader)) {
				Map<String, Integer> headerIndex = normalizeHeaders(parser.getHeaderMap().keySet());
				validateHeaders(headerIndex);

				for (CSVRecord r : parser) {
					totalRecords++;
					List<String> values = new ArrayList<>(r.size());
					for (int i = 0; i < r.size(); i++) {
						values.add(r.get(i));
					}
					processRawRow(r.getRecordNumber(), headerIndex, values, rows, errors);
					if (rows.size() + errors.size() >= effectiveChunkSize) {
						chunkConsumer.accept(rows, errors);
						rows = new ArrayList<>(effectiveChunkSize);
						errors = new ArrayList<>();
					}
				}
			}
		}

		if (!rows.isEmpty() || !errors.isEmpty()) {
			chunkConsumer.accept(rows, errors);
		}
		return totalRecords;
	}

	private long parseXlsxInChunks(Path filePath, int chunkSize,
			BiConsumer<List<PortalPayment>, List<ParseError>> chunkConsumer) throws IOException {
		int effectiveChunkSize = Math.max(1, chunkSize);
		List<PortalPayment> rows = new ArrayList<>(effectiveChunkSize);
		List<ParseError> errors = new ArrayList<>();
		long totalRecords = 0;

		try (ZipFile zip = new ZipFile(filePath.toFile())) {
			List<String> sharedStrings = readSharedStrings(zip);
			ZipEntry sheet = findFirstSheet(zip);
			if (sheet == null) {
				throw new IllegalArgumentException("Excel workbook does not contain a worksheet");
			}

			XMLInputFactory factory = safeXmlFactory();
			try (InputStream in = zip.getInputStream(sheet)) {
				XMLStreamReader reader = factory.createXMLStreamReader(in);
				Map<String, Integer> headerIndex = null;
				List<String> currentRow = new ArrayList<>();
				int currentCol = -1;
				String cellType = null;
				boolean inValue = false;
				StringBuilder textBuf = new StringBuilder();
				long rowNumber = 0;

				while (reader.hasNext()) {
					int event = reader.next();
					if (event == XMLStreamConstants.START_ELEMENT) {
						String local = reader.getLocalName();
						if ("row".equals(local)) {
							currentRow.clear();
							rowNumber++;
						} else if ("c".equals(local)) {
							String ref = reader.getAttributeValue(null, "r");
							currentCol = ref != null ? columnIndexFromRef(ref) : currentRow.size();
							cellType = reader.getAttributeValue(null, "t");
							while (currentRow.size() <= currentCol) {
								currentRow.add(null);
							}
						} else if ("v".equals(local) || "t".equals(local)) {
							inValue = true;
							textBuf.setLength(0);
						}
					} else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
						if (inValue) {
							textBuf.append(reader.getText());
						}
					} else if (event == XMLStreamConstants.END_ELEMENT) {
						String local = reader.getLocalName();
						if ("v".equals(local) || "t".equals(local)) {
							inValue = false;
							if (currentCol >= 0) {
								String val = resolveCellValue(cellType, textBuf.toString(), sharedStrings);
								currentRow.set(currentCol, val);
							}
						} else if ("row".equals(local)) {
							if (headerIndex == null) {
								if (!isRowEmpty(currentRow)) {
									headerIndex = normalizeHeaders(currentRow);
									validateHeaders(headerIndex);
								}
							} else if (!isRowEmpty(currentRow)) {
								totalRecords++;
								processRawRow(rowNumber, headerIndex, currentRow, rows, errors);
								if (rows.size() + errors.size() >= effectiveChunkSize) {
									chunkConsumer.accept(rows, errors);
									rows = new ArrayList<>(effectiveChunkSize);
									errors = new ArrayList<>();
								}
							}
						}
					}
				}
			} catch (XMLStreamException e) {
				throw new IllegalArgumentException("Invalid Excel (.xlsx) worksheet XML: " + e.getMessage(), e);
			}
		}

		if (!rows.isEmpty() || !errors.isEmpty()) {
			chunkConsumer.accept(rows, errors);
		}
		return totalRecords;
	}

	private static void processRawRow(long rowNum, Map<String, Integer> headerIndex, List<String> values,
			List<PortalPayment> rows, List<ParseError> errors) {
		String challanNo = col(headerIndex, values, "challan_no");
		String status = colAny(headerIndex, values, "payment_status", "status");
		String channel = colAny(headerIndex, values, "payment_channel", "channel");
		String receiptRef = colAny(headerIndex, values, "receipt_ref", "receipt_no", "transaction_ref");
		String posTerminalId = col(headerIndex, values, "pos_terminal_id");
		String locationCode = col(headerIndex, values, "location_code");

		Long amountPaise;
		try {
			amountPaise = parseAmountPaise(headerIndex, values);
		} catch (NumberFormatException e) {
			errors.add(new ParseError(challanNo, RejectReason.INVALID_AMOUNT,
					"amount is not a valid number on row " + rowNum));
			return;
		}

		Instant paidAt;
		Instant updatedAt;
		try {
			paidAt = parseInstant(col(headerIndex, values, "paid_at"));
			String updatedRaw = col(headerIndex, values, "updated_at");
			updatedAt = updatedRaw != null ? parseInstant(updatedRaw) : paidAt;
		} catch (DateTimeParseException | NumberFormatException e) {
			errors.add(new ParseError(challanNo, RejectReason.INVALID_VALUE,
					"invalid date/time on row " + rowNum));
			return;
		}

		rows.add(new PortalPayment(challanNo, status, amountPaise, paidAt, channel, receiptRef, posTerminalId,
				locationCode, updatedAt));
	}

	private static Long parseAmountPaise(Map<String, Integer> headerIndex, List<String> values) {
		String paise = col(headerIndex, values, "amount_paise");
		if (paise != null) {
			return new BigDecimal(paise).setScale(0, RoundingMode.HALF_UP).longValueExact();
		}
		String rupees = colAny(headerIndex, values, "amount_rupees", "amount");
		if (rupees == null) {
			return null;
		}
		return new BigDecimal(rupees).multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP)
				.longValueExact();
	}

	private static Instant parseInstant(String s) {
		if (s == null) {
			return null;
		}
		String trimmed = s.trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		try {
			return OffsetDateTime.parse(trimmed).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		try {
			return LocalDateTime.parse(trimmed, SPACE_TS).atZone(IST).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		try {
			return LocalDateTime.parse(trimmed, SPACE_TS_MILLIS).atZone(IST).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		try {
			return LocalDateTime.parse(trimmed).atZone(IST).toInstant();
		} catch (DateTimeParseException ignored) {
		}
		// Excel serial date number (e.g., 46357.375)
		double serial = Double.parseDouble(trimmed);
		if (serial >= 20000 && serial < 100000) {
			long days = (long) Math.floor(serial);
			long nanos = Math.round((serial - days) * 86_400_000_000_000.0);
			return EXCEL_EPOCH.plusDays(days).atStartOfDay(IST).toInstant().plusNanos(nanos);
		}
		throw new DateTimeParseException("Unrecognized date/time", trimmed, 0);
	}

	private static Map<String, Integer> normalizeHeaders(Iterable<String> rawHeaders) {
		Map<String, Integer> map = new HashMap<>();
		int idx = 0;
		for (String h : rawHeaders) {
			if (h != null && !h.isBlank()) {
				map.put(h.trim().toLowerCase(Locale.ROOT), idx);
			}
			idx++;
		}
		return map;
	}

	private static void validateHeaders(Map<String, Integer> headers) {
		List<String> missing = new ArrayList<>();
		if (!headers.containsKey("challan_no")) {
			missing.add("challan_no");
		}
		if (!headers.containsKey("payment_status") && !headers.containsKey("status")) {
			missing.add("payment_status");
		}
		if (!headers.containsKey("amount_paise") && !headers.containsKey("amount")
				&& !headers.containsKey("amount_rupees")) {
			missing.add("amount_paise");
		}
		if (!headers.containsKey("paid_at")) {
			missing.add("paid_at");
		}
		if (!headers.containsKey("payment_channel") && !headers.containsKey("channel")) {
			missing.add("payment_channel");
		}
		if (!headers.containsKey("receipt_ref") && !headers.containsKey("receipt_no")
				&& !headers.containsKey("transaction_ref")) {
			missing.add("receipt_ref");
		}
		if (!missing.isEmpty()) {
			throw new IllegalArgumentException("Missing columns: " + String.join(", ", missing));
		}
	}

	private static String col(Map<String, Integer> headers, List<String> values, String key) {
		Integer idx = headers.get(key);
		if (idx == null || idx < 0 || idx >= values.size()) {
			return null;
		}
		String v = values.get(idx);
		return (v == null || v.isBlank()) ? null : v.trim();
	}

	private static String colAny(Map<String, Integer> headers, List<String> values, String... keys) {
		for (String k : keys) {
			if (headers.containsKey(k)) {
				return col(headers, values, k);
			}
		}
		return null;
	}

	private static boolean isRowEmpty(List<String> row) {
		for (String s : row) {
			if (s != null && !s.isBlank()) {
				return false;
			}
		}
		return true;
	}

	private static List<String> readSharedStrings(ZipFile zip) throws IOException {
		ZipEntry entry = zip.getEntry("xl/sharedStrings.xml");
		if (entry == null) {
			return List.of();
		}
		List<String> list = new ArrayList<>();
		XMLInputFactory factory = safeXmlFactory();
		try (InputStream in = zip.getInputStream(entry)) {
			XMLStreamReader reader = factory.createXMLStreamReader(in);
			StringBuilder current = null;
			boolean inText = false;
			while (reader.hasNext()) {
				int event = reader.next();
				if (event == XMLStreamConstants.START_ELEMENT) {
					String local = reader.getLocalName();
					if ("si".equals(local)) {
						current = new StringBuilder();
					} else if ("t".equals(local) && current != null) {
						inText = true;
					}
				} else if ((event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) && inText) {
					current.append(reader.getText());
				} else if (event == XMLStreamConstants.END_ELEMENT) {
					String local = reader.getLocalName();
					if ("t".equals(local)) {
						inText = false;
					} else if ("si".equals(local) && current != null) {
						list.add(current.toString());
						current = null;
					}
				}
			}
		} catch (XMLStreamException e) {
			throw new IllegalArgumentException("Invalid Excel sharedStrings XML: " + e.getMessage(), e);
		}
		return list;
	}

	private static ZipEntry findFirstSheet(ZipFile zip) {
		ZipEntry sheet1 = zip.getEntry("xl/worksheets/sheet1.xml");
		if (sheet1 != null) {
			return sheet1;
		}
		return zip.stream().filter(e -> e.getName().startsWith("xl/worksheets/sheet") && e.getName().endsWith(".xml"))
				.findFirst().orElse(null);
	}

	private static String resolveCellValue(String cellType, String raw, List<String> sharedStrings) {
		if ("s".equals(cellType)) {
			int idx = Integer.parseInt(raw.trim());
			return idx >= 0 && idx < sharedStrings.size() ? sharedStrings.get(idx) : null;
		}
		return raw;
	}

	private static int columnIndexFromRef(String ref) {
		int col = 0;
		for (int i = 0; i < ref.length(); i++) {
			char ch = ref.charAt(i);
			if (ch >= 'A' && ch <= 'Z') {
				col = col * 26 + (ch - 'A' + 1);
			} else if (ch >= 'a' && ch <= 'z') {
				col = col * 26 + (ch - 'a' + 1);
			} else {
				break;
			}
		}
		return col - 1;
	}

	private static XMLInputFactory safeXmlFactory() {
		XMLInputFactory factory = XMLInputFactory.newInstance();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
		factory.setProperty("javax.xml.stream.isSupportingExternalEntities", Boolean.FALSE);
		return factory;
	}
}
