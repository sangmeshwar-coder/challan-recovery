package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendRequest;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendResult;
import com.fortune4.challanrecovery.channel.whatsapp.client.WhatsAppClient;
import com.fortune4.challanrecovery.channel.whatsapp.config.WhatsAppProperties;
import com.fortune4.challanrecovery.channel.whatsapp.service.WhatsAppSender;
import com.sun.net.httpserver.HttpServer;

class WhatsAppSenderTest {

	@Test
	void sendsTemplateMessageWith91PrefixAndParsesMessageId() throws Exception {
		AtomicReference<String> capturedBody = new AtomicReference<>();
		AtomicReference<String> capturedAuth = new AtomicReference<>();

		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/v17.0/651300701403441/messages", exchange -> {
			capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] resp = "{\"messages\":[{\"id\":\"wamid.HBgMTest123\"}]}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, resp.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(resp);
			}
		});
		server.start();
		try {
			String baseUrl = "http://localhost:" + server.getAddress().getPort();
			WhatsAppProperties props = new WhatsAppProperties(baseUrl, "v17.0", "651300701403441",
					"test-secret-token", null, null, "challan_reminder");
			WhatsAppClient client = new WhatsAppClient(RestClient.builder().baseUrl(baseUrl).build(), props);
			WhatsAppSender sender = new WhatsAppSender(client, props);

			SendResult result = sender.send(new SendRequest("REF-1", "9876543210", "Hindi",
					null, List.of("1", "2", "1500", "https://pay.local/abc")));

			assertThat(result.status()).isEqualTo(MessageStatus.SUBMITTED);
			assertThat(result.providerMsgId()).isEqualTo("wamid.HBgMTest123");
			assertThat(capturedAuth.get()).isEqualTo("Bearer test-secret-token");
			assertThat(capturedBody.get()).contains("\"to\":\"919876543210\"");
			assertThat(capturedBody.get()).contains("\"code\":\"hi\"");
		} finally {
			server.stop(0);
		}
	}

	@Test
	void handles429WithRetryAfterHeader() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/v17.0/651300701403441/messages", exchange -> {
			byte[] resp = "{\"error\":{\"message\":\"Rate limit hit\"}}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Retry-After", "45");
			exchange.sendResponseHeaders(429, resp.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(resp);
			}
		});
		server.start();
		try {
			String baseUrl = "http://localhost:" + server.getAddress().getPort();
			WhatsAppProperties props = new WhatsAppProperties(baseUrl, "v17.0", "651300701403441",
					"test-secret-token", null, null, "challan_reminder");
			WhatsAppClient client = new WhatsAppClient(RestClient.builder().baseUrl(baseUrl).build(), props);
			WhatsAppSender sender = new WhatsAppSender(client, props);

			SendResult result = sender.send(new SendRequest("REF-2", "9876543210", "English",
					null, List.of("1", "1", "500", "https://pay.local/xyz")));

			assertThat(result.status()).isEqualTo(MessageStatus.FAILED);
			assertThat(result.retryAfterSeconds()).isEqualTo(45L);
			assertThat(result.failureReason()).contains("HTTP 429");
		} finally {
			server.stop(0);
		}
	}
}
