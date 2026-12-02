package com.fortune4.challanrecovery.imports.dto;

import java.util.List;

public record PaymentPage(List<PortalPayment> records, String nextCursor) {

}
