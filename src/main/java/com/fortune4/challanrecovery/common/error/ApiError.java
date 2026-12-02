package com.fortune4.challanrecovery.common.error;

import java.util.List;

public record ApiError(Body error) {
	public record Body(String code, String message, String requestId, List<String> details) {
	}
}
