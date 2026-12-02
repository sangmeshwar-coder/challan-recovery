package com.fortune4.challanrecovery.imports.service;

import com.fortune4.challanrecovery.imports.enums.RejectReason;

public record Rejection(RejectReason reason, String detail) {
}
