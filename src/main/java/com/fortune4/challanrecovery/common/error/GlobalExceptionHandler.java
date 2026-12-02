package com.fortune4.challanrecovery.common.error;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(ApiException.class)
	public ResponseEntity<ApiError> handle(ApiException e, HttpServletRequest request) {
		// String requestId = request.getHeader("X-Request-Id");
		// if (requestId == null || requestId.isBlank()) requestId =
		// UUID.randomUUID().toString();

		String requestId = RequestIds.resolve(request);
		return ResponseEntity.status(e.getStatus()).header("X-Request-Id", requestId)
				.body(new ApiError(new ApiError.Body(e.getCode(), e.getMessage(), requestId, List.of())));
	}

}
