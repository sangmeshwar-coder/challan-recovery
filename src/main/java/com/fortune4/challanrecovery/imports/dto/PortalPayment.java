package com.fortune4.challanrecovery.imports.dto;

import java.time.Instant;

public record PortalPayment(String challanNo, String paymentStatus, Long amountPaise, Instant paidAt,
		String paymentChannel, String receiptRef, String posTerminalId, String locationCode, Instant updatedAt) {
}
