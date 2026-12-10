package com.fortune4.challanrecovery.channel.whatsapp.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fortune4.challanrecovery.channel.whatsapp.config.WhatsAppProperties;
import com.fortune4.challanrecovery.channel.whatsapp.service.WhatsAppWebhookService;

@RestController
@RequestMapping("/v1/webhooks/whatsapp")
public class WhatsAppWebhookController {

	private final WhatsAppProperties props;
	private final WhatsAppWebhookService webhookService;
	private final TaskExecutor executor;

	public WhatsAppWebhookController(
			WhatsAppProperties props,
			WhatsAppWebhookService webhookService,
			@Qualifier("applicationTaskExecutor") TaskExecutor executor) {
		this.props = props;
		this.webhookService = webhookService;
		this.executor = executor;
	}

	@GetMapping("/status")
	public ResponseEntity<String> verifyWebhook(
			@RequestParam(name = "hub.mode", required = false) String mode,
			@RequestParam(name = "hub.verify_token", required = false) String verifyToken,
			@RequestParam(name = "hub.challenge", required = false) String challenge) {
		if ("subscribe".equals(mode) && props.verifyToken() != null && !props.verifyToken().isBlank()
				&& props.verifyToken().equals(verifyToken)) {
			return ResponseEntity.ok(challenge != null ? challenge : "");
		}
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Verification failed");
	}

	@PostMapping("/status")
	public ResponseEntity<Void> statusWebhook(
			@RequestBody byte[] rawBody,
			@RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
		if (!webhookService.verifySignature(rawBody, signature)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		String body = new String(rawBody, StandardCharsets.UTF_8);
		executor.execute(() -> webhookService.processStatusWebhook(body));
		return ResponseEntity.ok().build();
	}

	@PostMapping("/inbound")
	public ResponseEntity<Void> inboundWebhook(
			@RequestBody byte[] rawBody,
			@RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
		if (!webhookService.verifySignature(rawBody, signature)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		String body = new String(rawBody, StandardCharsets.UTF_8);
		executor.execute(() -> webhookService.processInboundWebhook(body));
		return ResponseEntity.ok().build();
	}
}
