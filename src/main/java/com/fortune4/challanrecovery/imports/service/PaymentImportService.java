package com.fortune4.challanrecovery.imports.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.challan.entity.Challan;
import com.fortune4.challanrecovery.challan.enums.ChallanStatus;
import com.fortune4.challanrecovery.challan.repository.ChallanRepository;
import com.fortune4.challanrecovery.imports.client.PaymentPortalClient;
import com.fortune4.challanrecovery.imports.dto.PaymentPage;
import com.fortune4.challanrecovery.imports.dto.PortalPayment;
import com.fortune4.challanrecovery.imports.entity.ImportCounts;
import com.fortune4.challanrecovery.imports.entity.RejectedRecord;
import com.fortune4.challanrecovery.imports.enums.RejectReason;
import com.fortune4.challanrecovery.imports.repositories.RejectedRecordRepository;
import com.fortune4.challanrecovery.payment.entity.Payment;
import com.fortune4.challanrecovery.payment.enums.PaymentChannel;
import com.fortune4.challanrecovery.payment.enums.PaymentStatus;
import com.fortune4.challanrecovery.payment.repository.PaymentRepository;

@Service 
public class PaymentImportService implements FeedProcessor {

    private final PaymentPortalClient client;
    private final ChallanRepository challans;
    private final PaymentRepository payments;
    private final RejectedRecordRepository rejects;
    private final TransactionTemplate tx;

    public PaymentImportService(PaymentPortalClient client, ChallanRepository challans,
            PaymentRepository payments, RejectedRecordRepository rejects, TransactionTemplate tx) {
        this.client = client; this.challans = challans; this.payments = payments;
        this.rejects = rejects; this.tx = tx;
    }

    @Override
    public boolean supports(String source) { return "payments".equals(source); }

    @Override
    public void process(String source, Long runId, Instant since, ImportCounts counts) {
        String cursor = null;
        do {
            PaymentPage page = client.fetchPayments(since, cursor);
            tx.executeWithoutResult(s -> processPage(runId, page.records(), counts));
            cursor = page.nextCursor();
        } while (cursor != null);
    }

    private void processPage(Long runId, List<PortalPayment> records, ImportCounts c) {
        for (PortalPayment p : records) {
            c.received++;
            Rejection rej = validate(p);
            Optional<Challan> found = rej == null
                    ? challans.findByChallanNo(p.challanNo().trim()) : Optional.empty();
            if (rej == null && found.isEmpty()) {
                rej = new Rejection(RejectReason.UNKNOWN_CHALLAN, "no challan " + p.challanNo());
            }
            if (rej != null) {
                rejects.save(new RejectedRecord(runId, p.challanNo(), null, rej.reason(), rej.detail()));
                c.rejected++;
                continue;
            }

            Challan challan = found.get();
            Payment incoming = toPayment(p, challan.getId());
            Optional<Payment> existing =
                    payments.findByChallanIdAndReceiptRef(challan.getId(), incoming.getReceiptRef());
            if (existing.isEmpty()) {
                payments.save(incoming);
                c.inserted++;
            } else if (incoming.getPortalUpdatedAt().isAfter(existing.get().getPortalUpdatedAt())) {
                existing.get().copyFrom(incoming);
                c.updated++;
            } else {
                c.unchanged++;
                continue;
            }
            applyToChallan(challan);
        }
    }

    // A challan is PAID while at least one SUCCESS payment stands; otherwise it is open again.
    private void applyToChallan(Challan challan) {
        boolean paid = payments.existsByChallanIdAndStatus(challan.getId(), PaymentStatus.SUCCESS);
        if (paid && challan.getStatus() == ChallanStatus.PENDING) {
            challan.setStatus(ChallanStatus.PAID);
        } else if (!paid && challan.getStatus() == ChallanStatus.PAID) {
            challan.setStatus(ChallanStatus.PENDING);
        }
    }

    private Rejection validate(PortalPayment p) {
        String missing = firstMissing(p);
        if (missing != null) return new Rejection(RejectReason.MISSING_FIELD, missing + " is missing");
        if (p.amountPaise() <= 0) return new Rejection(RejectReason.INVALID_AMOUNT, "amount must be above zero");
        if (parseEnum(PaymentStatus.class, p.paymentStatus()) == null)
            return new Rejection(RejectReason.INVALID_VALUE, "unknown payment_status " + p.paymentStatus());
        if (parseEnum(PaymentChannel.class, p.paymentChannel()) == null)
            return new Rejection(RejectReason.INVALID_VALUE, "unknown payment_channel " + p.paymentChannel());
        return null;
    }

    private static String firstMissing(PortalPayment p) {
        if (isBlank(p.challanNo())) return "challan_no";
        if (isBlank(p.paymentStatus())) return "payment_status";
        if (p.amountPaise() == null) return "amount_paise";
        if (p.paidAt() == null) return "paid_at";
        if (isBlank(p.paymentChannel())) return "payment_channel";
        if (isBlank(p.receiptRef())) return "receipt_ref";
        if (p.updatedAt() == null) return "updated_at";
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
    
    private static boolean isBlank(String s) { return s == null || s.isBlank(); }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String v) {
        try { return Enum.valueOf(type, v.trim().toUpperCase()); }
        catch (IllegalArgumentException e) { return null; }
    }
}
