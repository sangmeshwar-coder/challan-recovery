package com.fortune4.challanrecovery.imports.client;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.imports.dto.PaymentPage;
import com.fortune4.challanrecovery.imports.dto.PortalPayment;

@Component
class MockPaymentPortalClient implements PaymentPortalClient {

	private static final Instant T = Instant.parse("2026-11-20T08:00:00Z");
	private static final int PAGE_SIZE = 2;

	private static final List<PortalPayment> DATA = List.of(pay("MH2026091400123", "SUCCESS", 100000L, "RCPT-1001", T),
			pay("MH2026091400124", "SUCCESS", 50000L, "RCPT-1002", T),
			pay("MH2026091400124", "REVERSED", 50000L, "RCPT-1002", T.plusSeconds(3600)), // reversal, same receipt
			pay("MH9999999999999", "SUCCESS", 90000L, "RCPT-1003", T), // challan we don't have
			pay("MH2026091400125", "SUCCESS", 0L, "RCPT-1004", T) // bad: zero amount
	);

	private static PortalPayment pay(String no, String status, Long paise, String receipt, Instant updatedAt) {
		return new PortalPayment(no, status, paise, T.minusSeconds(600), "POS", receipt, "POS-0042", "PUN-BOOTH-3",
				updatedAt);
	}

	@Override
	public PaymentPage fetchPayments(Instant updatedSince, String cursor) {
		List<PortalPayment> changed = DATA.stream()
				.filter(p -> updatedSince == null || p.updatedAt().isAfter(updatedSince)).toList();
		int from = cursor == null ? 0 : Integer.parseInt(cursor);
		int to = Math.min(from + PAGE_SIZE, changed.size());
		String next = to < changed.size() ? String.valueOf(to) : null;
		return new PaymentPage(changed.subList(from, to), next);
	}
}
