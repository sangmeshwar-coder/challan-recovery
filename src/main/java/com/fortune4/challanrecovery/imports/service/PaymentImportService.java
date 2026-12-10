package com.fortune4.challanrecovery.imports.service;

import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.batchInsertRejects;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.buildReject;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.errorMessage;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.isBlank;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.parseEnum;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.setNullableString;
import static com.fortune4.challanrecovery.imports.service.ImportBatchSupport.updateRunProgress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.campaign.service.CampaignAttributionService;
import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.imports.client.PaymentPortalClient;
import com.fortune4.challanrecovery.imports.dto.PaymentPage;
import com.fortune4.challanrecovery.imports.dto.PortalPayment;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;
import com.fortune4.challanrecovery.payment.entity.Payment;
import com.fortune4.challanrecovery.payment.enums.PaymentChannel;
import com.fortune4.challanrecovery.payment.enums.PaymentStatus;

@Service
public class PaymentImportService implements FeedProcessor {

	private static final Logger log = LoggerFactory.getLogger(PaymentImportService.class);
	private static final int FILE_CHUNK = 1000;

	private static final String UPSERT_PAYMENT_SQL = """
			INSERT INTO payment (
			    challan_id, receipt_ref, status, amount_paise, paid_at,
			    payment_channel, pos_terminal_id, location_code, portal_updated_at
			) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (challan_id, receipt_ref) DO UPDATE SET
			    status = EXCLUDED.status,
			    amount_paise = EXCLUDED.amount_paise,
			    paid_at = EXCLUDED.paid_at,
			    payment_channel = EXCLUDED.payment_channel,
			    pos_terminal_id = EXCLUDED.pos_terminal_id,
			    location_code = EXCLUDED.location_code,
			    portal_updated_at = EXCLUDED.portal_updated_at
			WHERE EXCLUDED.portal_updated_at > payment.portal_updated_at
			""";

	private record ChallanRef(long id, ChallanStatus status) {
	}

	private record PaymentKey(long challanId, String receiptRef) {
	}

	private record ExistingPaymentState(Map<PaymentKey, Instant> updatedAtByKey,
			Map<Long, Map<String, PaymentStatus>> statusesByChallan) {
	}

	private final PaymentPortalClient client;
	private final SyncRunRepository runs;
	private final TransactionTemplate tx;
	private final JdbcTemplate jdbc;
	private final PaymentFileParser fileParser;
	private final CampaignAttributionService campaignAttributionService;

	public PaymentImportService(PaymentPortalClient client, SyncRunRepository runs, TransactionTemplate tx,
			JdbcTemplate jdbc, PaymentFileParser fileParser, CampaignAttributionService campaignAttributionService) {
		this.client = client;
		this.runs = runs;
		this.tx = tx;
		this.jdbc = jdbc;
		this.fileParser = fileParser;
		this.campaignAttributionService = campaignAttributionService;
	}

	@Override
	public boolean supports(String source) {
		return "payments".equals(source);
	}

	@Override
	public void process(String source, Long runId, Instant since, ImportCounts counts) {
		String cursor = null;
		do {
			PaymentPage page = client.fetchPayments(since, cursor);
			if (page == null) {
				throw new IllegalStateException("Payment portal API returned a null response");
			}
			if (page.records() == null) {
				throw new IllegalStateException("Payment portal API response contains null records");
			}

			String nextCursor = page.nextCursor();
			tx.executeWithoutResult(s -> {
				processPage(runId, page.records(), counts);
				updateRunProgress(jdbc, runId, counts, nextCursor);
			});
			cursor = nextCursor;
		} while (cursor != null);
	}

	public SyncRun executeFileRun(Long runId, Path filePath) {
		SyncRun run = runs.findById(runId)
				.orElseThrow(() -> new IllegalArgumentException("Sync run not found: " + runId));

		ImportCounts counts = new ImportCounts();
		try {
			fileParser.parseInChunks(filePath, FILE_CHUNK, (rows, errors) -> tx.executeWithoutResult(t -> {
				if (!errors.isEmpty()) {
					List<RejectedRecord> parseRejects = new ArrayList<>(errors.size());
					for (var e : errors) {
						parseRejects.add(buildReject(run.getId(), e.challanNo(), null, e.reason(), e.detail()));
						counts.received++;
						counts.rejected++;
					}
					batchInsertRejects(jdbc, parseRejects);
				}
				if (!rows.isEmpty()) {
					processPage(run.getId(), rows, counts);
				}
				updateRunProgress(jdbc, run.getId(), counts, null);
			}));
			run.finish(SyncRunStatus.SUCCESS, counts, null);
		} catch (Exception e) {
			log.error("Payment file import run {} failed", runId, e);
			run.finish(SyncRunStatus.FAILED, counts, errorMessage(e));
		} finally {
			try {
				Files.deleteIfExists(filePath);
			} catch (IOException ioe) {
				log.warn("Could not delete temp payment file {}", filePath, ioe);
			}
		}

		return runs.save(run);
	}

	private void processPage(Long runId, List<PortalPayment> records, ImportCounts c) {
		if (records.isEmpty()) {
			return;
		}

		List<RejectedRecord> pageRejects = new ArrayList<>();
		List<PortalPayment> syntacticallyValid = new ArrayList<>(records.size());

		for (PortalPayment p : records) {
			c.received++;
			Rejection rej = validate(p);
			if (rej != null) {
				pageRejects.add(buildReject(runId, p.challanNo(), null, rej.reason(), rej.detail()));
				c.rejected++;
				continue;
			}
			syntacticallyValid.add(p);
		}

		if (syntacticallyValid.isEmpty()) {
			batchInsertRejects(jdbc, pageRejects);
			return;
		}

		List<String> challanNos = syntacticallyValid.stream().map(p -> p.challanNo().trim()).distinct().toList();
		Map<String, ChallanRef> challanByNo = fetchChallansByNo(challanNos);

		List<Payment> resolvedPayments = new ArrayList<>(syntacticallyValid.size());
		Map<Long, ChallanRef> challanById = new HashMap<>(challanByNo.size() * 2);

		for (PortalPayment p : syntacticallyValid) {
			String no = p.challanNo().trim();
			ChallanRef challan = challanByNo.get(no);
			if (challan == null) {
				pageRejects.add(buildReject(runId, p.challanNo(), null, RejectReason.UNKNOWN_CHALLAN,
						"no challan " + p.challanNo()));
				c.rejected++;
				continue;
			}
			challanById.put(challan.id(), challan);
			resolvedPayments.add(toPayment(p, challan.id()));
		}

		batchInsertRejects(jdbc, pageRejects);

		if (resolvedPayments.isEmpty()) {
			return;
		}

		List<Long> challanIds = new ArrayList<>(challanById.keySet());
		ExistingPaymentState existingState = fetchExistingPayments(challanIds);
		Map<PaymentKey, Instant> existingUpdatedAt = existingState.updatedAtByKey();
		Map<Long, Map<String, PaymentStatus>> statusesByChallan = existingState.statusesByChallan();

		Map<PaymentKey, Payment> upsertByKey = new LinkedHashMap<>();
		Set<Long> affectedChallanIds = new LinkedHashSet<>();

		for (Payment incoming : resolvedPayments) {
			PaymentKey key = new PaymentKey(incoming.getChallanId(), incoming.getReceiptRef());
			Instant existingTs = existingUpdatedAt.get(key);
			Instant incomingTs = incoming.getPortalUpdatedAt();

			if (existingTs == null) {
				c.inserted++;
			} else if (incomingTs.isAfter(existingTs)) {
				c.updated++;
			} else {
				c.unchanged++;
				continue;
			}

			existingUpdatedAt.put(key, incomingTs);
			upsertByKey.put(key, incoming);
			statusesByChallan.computeIfAbsent(incoming.getChallanId(), k -> new HashMap<>())
					.put(incoming.getReceiptRef(), incoming.getStatus());
			affectedChallanIds.add(incoming.getChallanId());
		}

		if (!upsertByKey.isEmpty()) {
			batchUpsertPayments(new ArrayList<>(upsertByKey.values()));
			batchUpdateChallanStatuses(affectedChallanIds, challanById, statusesByChallan);
		}
	}

	private Map<String, ChallanRef> fetchChallansByNo(List<String> challanNos) {
		Map<String, ChallanRef> map = new HashMap<>(challanNos.size() * 2);
		jdbc.query(con -> {
			PreparedStatement ps = con
					.prepareStatement("SELECT id, challan_no, status FROM challan WHERE challan_no = ANY(?)");
			Array arr = con.createArrayOf("varchar", challanNos.toArray(String[]::new));
			ps.setArray(1, arr);
			return ps;
		}, rs -> {
			map.put(rs.getString("challan_no"),
					new ChallanRef(rs.getLong("id"), ChallanStatus.valueOf(rs.getString("status"))));
		});
		return map;
	}

	private ExistingPaymentState fetchExistingPayments(List<Long> challanIds) {
		Map<PaymentKey, Instant> updatedAtByKey = new HashMap<>(challanIds.size() * 2);
		Map<Long, Map<String, PaymentStatus>> statusesByChallan = new HashMap<>(challanIds.size() * 2);

		jdbc.query(con -> {
			PreparedStatement ps = con.prepareStatement(
					"SELECT challan_id, receipt_ref, status, portal_updated_at FROM payment WHERE challan_id = ANY(?)");
			Array arr = con.createArrayOf("bigint", challanIds.toArray(Long[]::new));
			ps.setArray(1, arr);
			return ps;
		}, rs -> {
			long challanId = rs.getLong("challan_id");
			String receiptRef = rs.getString("receipt_ref");
			PaymentStatus status = PaymentStatus.valueOf(rs.getString("status"));
			Instant updatedAt = rs.getTimestamp("portal_updated_at").toInstant();

			updatedAtByKey.put(new PaymentKey(challanId, receiptRef), updatedAt);
			statusesByChallan.computeIfAbsent(challanId, k -> new HashMap<>()).put(receiptRef, status);
		});

		return new ExistingPaymentState(updatedAtByKey, statusesByChallan);
	}

	private void batchUpsertPayments(List<Payment> batch) {
		jdbc.batchUpdate(UPSERT_PAYMENT_SQL, new BatchPreparedStatementSetter() {
			@Override
			public void setValues(PreparedStatement ps, int i) throws SQLException {
				Payment p = batch.get(i);
				ps.setLong(1, p.getChallanId());
				ps.setString(2, p.getReceiptRef());
				ps.setString(3, p.getStatus().name());
				ps.setLong(4, p.getAmountPaise());
				ps.setTimestamp(5, Timestamp.from(p.getPaidAt()));
				ps.setString(6, p.getPaymentChannel().name());
				setNullableString(ps, 7, p.getPosTerminalId());
				setNullableString(ps, 8, p.getLocationCode());
				ps.setTimestamp(9, Timestamp.from(p.getPortalUpdatedAt()));
			}

			@Override
			public int getBatchSize() {
				return batch.size();
			}
		});
	}

	// A challan is PAID while at least one SUCCESS payment stands; otherwise it is open again.
	private void batchUpdateChallanStatuses(Set<Long> affectedChallanIds, Map<Long, ChallanRef> challanById,
			Map<Long, Map<String, PaymentStatus>> statusesByChallan) {
		List<Long> toMarkPaid = new ArrayList<>();
		List<Long> toMarkPending = new ArrayList<>();

		for (Long challanId : affectedChallanIds) {
			ChallanRef challan = challanById.get(challanId);
			boolean paid = statusesByChallan.getOrDefault(challanId, Map.of()).values()
					.contains(PaymentStatus.SUCCESS);
//			if (paid && challan.status() == ChallanStatus.PENDING) {
			if (paid && challan.status() != ChallanStatus.PAID) {
				toMarkPaid.add(challanId);
			} else if (!paid && challan.status() == ChallanStatus.PAID) {
				toMarkPending.add(challanId);
			}
		}

		updateChallanStatusBatch(toMarkPaid, ChallanStatus.PAID, ChallanStatus.PENDING);
		if (!toMarkPaid.isEmpty()) {
			campaignAttributionService.onChallansPaid(toMarkPaid);
		}
		updateChallanStatusBatch(toMarkPending, ChallanStatus.PENDING, ChallanStatus.PAID);
	}

	private void updateChallanStatusBatch(List<Long> challanIds, ChallanStatus targetStatus,
			ChallanStatus expectedStatus) {
		if (challanIds.isEmpty()) {
			return;
		}
		jdbc.update(con -> {
			PreparedStatement ps = con
					.prepareStatement("UPDATE challan SET status = ? WHERE id = ANY(?) AND status = ?");
			ps.setString(1, targetStatus.name());
			ps.setArray(2, con.createArrayOf("bigint", challanIds.toArray(Long[]::new)));
			ps.setString(3, expectedStatus.name());
			return ps;
		});
	}

	private Rejection validate(PortalPayment p) {
		String missing = firstMissing(p);
		if (missing != null)
			return new Rejection(RejectReason.MISSING_FIELD, missing + " is missing");
		if (p.amountPaise() <= 0)
			return new Rejection(RejectReason.INVALID_AMOUNT, "amount must be above zero");
		if (parseEnum(PaymentStatus.class, p.paymentStatus()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown payment_status " + p.paymentStatus());
		if (parseEnum(PaymentChannel.class, p.paymentChannel()) == null)
			return new Rejection(RejectReason.INVALID_VALUE, "unknown payment_channel " + p.paymentChannel());
		if (p.challanNo().trim().length() > 40)
			return new Rejection(RejectReason.INVALID_VALUE, "challan_no exceeds 40 characters");
		if (p.receiptRef().trim().length() > 60)
			return new Rejection(RejectReason.INVALID_VALUE, "receipt_ref exceeds 60 characters");
		if (p.posTerminalId() != null && p.posTerminalId().length() > 30)
			return new Rejection(RejectReason.INVALID_VALUE, "pos_terminal_id exceeds 30 characters");
		if (p.locationCode() != null && p.locationCode().length() > 30)
			return new Rejection(RejectReason.INVALID_VALUE, "location_code exceeds 30 characters");
		return null;
	}

	private static String firstMissing(PortalPayment p) {
		if (isBlank(p.challanNo()))
			return "challan_no";
		if (isBlank(p.paymentStatus()))
			return "payment_status";
		if (p.amountPaise() == null)
			return "amount_paise";
		if (p.paidAt() == null)
			return "paid_at";
		if (isBlank(p.paymentChannel()))
			return "payment_channel";
		if (isBlank(p.receiptRef()))
			return "receipt_ref";
		if (p.updatedAt() == null)
			return "updated_at";
		return null;
	}

	private Payment toPayment(PortalPayment p, Long challanId) {
		Payment pay = new Payment(challanId, p.receiptRef().trim(),
				parseEnum(PaymentStatus.class, p.paymentStatus()), p.amountPaise(), p.paidAt(),
				parseEnum(PaymentChannel.class, p.paymentChannel()), p.updatedAt());
		pay.setPosTerminalId(p.posTerminalId());
		pay.setLocationCode(p.locationCode());
		return pay;
	}
}
