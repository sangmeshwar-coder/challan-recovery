package com.fortune4.challanrecovery.imports.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.fortune4.challanrecovery.imports.dto.PortalPage;

@Component
public class PortalHttpClient implements ChallanPortalClient {

	private static final Logger log = LoggerFactory.getLogger(PortalHttpClient.class);
	private static final int DEFAULT_MAX_ATTEMPTS = 3;
	private static final long INITIAL_BACKOFF_MS = 500L;

	private final RestClient rest;
	private final int maxAttempts;
	private final long initialBackoffMs;

	@Autowired
	public PortalHttpClient(@Value("${challan.portal.base-url}") String baseUrl) {
		this(baseUrl, Duration.ofSeconds(10), Duration.ofSeconds(30), DEFAULT_MAX_ATTEMPTS, INITIAL_BACKOFF_MS);
	}

	PortalHttpClient(String baseUrl, Duration connectTimeout, Duration readTimeout, int maxAttempts,
			long initialBackoffMs) {
		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(connectTimeout)
				.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(readTimeout);

		this.rest = RestClient.builder()
				.baseUrl(baseUrl)
				.requestFactory(requestFactory)
				.build();
		this.maxAttempts = Math.max(1, maxAttempts);
		this.initialBackoffMs = Math.max(0L, initialBackoffMs);
	}

	@Override
	public PortalPage fetchPending(String source, Instant updatedSince, String cursor) {
		RuntimeException lastFailure = null;
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			try {
				return rest.get()
						.uri(uriBuilder -> {
							uriBuilder.path("/v1/challans")
									.queryParam("limit", 1000)
									.queryParam("status", "PENDING");

							if (updatedSince != null) {
								uriBuilder.queryParam("updated_since", updatedSince.toString());
							}

							if (cursor != null) {
								uriBuilder.queryParam("cursor", cursor);
							}

							return uriBuilder.build();
						})
						.retrieve()
						.body(PortalPage.class);
			} catch (HttpServerErrorException | ResourceAccessException e) {
				lastFailure = e;
			} catch (HttpClientErrorException e) {
				if (e.getStatusCode().value() != HttpStatus.TOO_MANY_REQUESTS.value()) {
					throw e;
				}
				lastFailure = e;
			}

			if (attempt < maxAttempts) {
				long delayMs = initialBackoffMs * (1L << (attempt - 1));
				log.warn("Portal fetch failed (source={}, cursor={}, attempt={}/{}): {}. Retrying in {}ms",
						source, cursor, attempt, maxAttempts, lastFailure.getMessage(), delayMs);
				sleep(delayMs);
			}
		}
		throw lastFailure;
	}

	private static void sleep(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			Thread.sleep(millis);
		} catch (InterruptedException ie) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting to retry portal request", ie);
		}
	}
}
