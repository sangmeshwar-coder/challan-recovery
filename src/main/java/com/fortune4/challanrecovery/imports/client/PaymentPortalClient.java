package com.fortune4.challanrecovery.imports.client;

import java.time.Instant;

import com.fortune4.challanrecovery.imports.dto.PaymentPage;

public interface PaymentPortalClient {
	PaymentPage fetchPayments(Instant updatedSince, String cursor);
}
