package com.fortune4.challanrecovery.common.error;

import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

public final class RequestIds {

	private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private RequestIds() {
	}

	public static String resolve(HttpServletRequest request) {
		String header = request.getHeader("X-Request-Id");
		return (header != null && SAFE.matcher(header).matches()) ? header : UUID.randomUUID().toString();
	}
}
