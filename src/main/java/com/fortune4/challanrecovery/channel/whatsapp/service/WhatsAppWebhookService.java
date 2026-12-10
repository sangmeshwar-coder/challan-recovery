package com.fortune4.challanrecovery.channel.whatsapp.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.entity.MessageLog;
import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.MessageLogRepository;
import com.fortune4.challanrecovery.channel.whatsapp.client.WhatsAppClient;
import com.fortune4.challanrecovery.channel.whatsapp.config.WhatsAppProperties;
import com.fortune4.challanrecovery.citizen.repository.CitizenRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class WhatsAppWebhookService {

	private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);

	private final WhatsAppProperties props;
	private final MessageLogRepository messageLogs;
	private final CitizenRepository citizens;
	private final CampaignAudienceRepository audiences;
	private final ObjectMapper objectMapper;

	public WhatsAppWebhookService(
			WhatsAppProperties props,
			MessageLogRepository messageLogs,
			CitizenRepository citizens,
			CampaignAudienceRepository audiences,
			ObjectMapper objectMapper) {
		this.props = props;
		this.messageLogs = messageLogs;
		this.citizens = citizens;
		this.audiences = audiences;
		this.objectMapper = objectMapper;
	}

	public boolean verifySignature(byte[] rawBody, String signatureHeader) {
		String secret = props.appSecret();
		if (secret == null || secret.isBlank()) {
			return true;
		}
		if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
			return false;
		}
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			byte[] expected = mac.doFinal(rawBody);
			byte[] provided = HexFormat.of().parseHex(signatureHeader.substring(7).trim());
			return MessageDigest.isEqual(expected, provided);
		} catch (Exception e) {
			return false;
		}
	}

	@Transactional
	public void processStatusWebhook(String rawBody) {
		try {
			JsonNode root = objectMapper.readTree(rawBody);
			JsonNode entries = root.path("entry");
			if (!entries.isArray()) {
				return;
			}
			for (JsonNode entry : entries) {
				for (JsonNode change : entry.path("changes")) {
					JsonNode statuses = change.path("value").path("statuses");
					if (!statuses.isArray()) {
						continue;
					}
					for (JsonNode st : statuses) {
						applyStatusUpdate(st);
					}
				}
			}
		} catch (Exception e) {
			log.error("Failed to process WhatsApp status webhook", e);
		}
	}

	private void applyStatusUpdate(JsonNode st) {
		String providerMsgId = st.path("id").asText(null);
		String statusStr = st.path("status").asText("");
		if (providerMsgId == null || providerMsgId.isBlank()) {
			return;
		}
		MessageLog msg = messageLogs.findByProviderMsgId(providerMsgId).orElse(null);
		if (msg == null) {
			log.debug("Ignoring status webhook for unknown providerMsgId={}", providerMsgId);
			return;
		}

		Instant eventTs = parseUnixTimestamp(st.path("timestamp").asText(null));
		switch (statusStr.toLowerCase(Locale.ROOT)) {
		case "sent" -> {
			if (msg.getStatus() == MessageStatus.QUEUED) {
				msg.setStatus(MessageStatus.SUBMITTED);
			}
			if (msg.getSentAt() == null) {
				msg.setSentAt(eventTs);
			}
		}
		case "delivered" -> {
			if (msg.getStatus() != MessageStatus.READ) {
				msg.setStatus(MessageStatus.DELIVERED);
			}
			if (msg.getDeliveredAt() == null) {
				msg.setDeliveredAt(eventTs);
			}
		}
		case "read" -> {
			msg.setStatus(MessageStatus.READ);
			if (msg.getDeliveredAt() == null) {
				msg.setDeliveredAt(eventTs);
			}
			if (msg.getReadAt() == null) {
				msg.setReadAt(eventTs);
			}
		}
		case "failed" -> {
			msg.setStatus(MessageStatus.FAILED);
			JsonNode errors = st.path("errors");
			if (errors.isArray() && !errors.isEmpty()) {
				String title = errors.get(0).path("title").asText("Delivery failed");
				String code = errors.get(0).path("code").asText("");
				msg.setFailureReason(code.isEmpty() ? title : code + ": " + title);
			} else if (msg.getFailureReason() == null) {
				msg.setFailureReason("Delivery failed");
			}
		}
		default -> log.debug("Unhandled WhatsApp status={} for providerMsgId={}", statusStr, providerMsgId);
		}
		messageLogs.save(msg);
	}

	@Transactional
	public void processInboundWebhook(String rawBody) {
		try {
			JsonNode root = objectMapper.readTree(rawBody);
			JsonNode entries = root.path("entry");
			if (!entries.isArray()) {
				return;
			}
			for (JsonNode entry : entries) {
				for (JsonNode change : entry.path("changes")) {
					JsonNode messages = change.path("value").path("messages");
					if (!messages.isArray()) {
						continue;
					}
					for (JsonNode m : messages) {
						handleInboundMessage(m);
					}
				}
			}
		} catch (Exception e) {
			log.error("Failed to process WhatsApp inbound webhook", e);
		}
	}

	private void handleInboundMessage(JsonNode m) {
		String from = m.path("from").asText("");
		String mobile10 = to10Digits(from);
		String payload = extractPayload(m);
		if (mobile10.isEmpty() || payload == null || payload.isBlank()) {
			return;
		}

		String normalized = payload.trim().toUpperCase(Locale.ROOT);
		if ("STOP".equals(normalized)) {
			int optOuts = citizens.optOutByMobile(mobile10);
			int stopped = audiences.stopByMobile(mobile10);
			log.info("Processed STOP from {} (citizensOptedOut={}, audienceStopped={})",
					WhatsAppClient.maskMobile(mobile10), optOuts, stopped);
		} else if ("ALREADY_PAID".equals(normalized)) {
			Instant resumeAt = Instant.now().plus(72, ChronoUnit.HOURS);
			int paused = audiences.pauseByMobile(mobile10, resumeAt);
			log.info("Processed ALREADY_PAID from {} (paused 72h, audienceRows={})",
					WhatsAppClient.maskMobile(mobile10), paused);
		} else if ("VIEW_DETAILS".equals(normalized) || "FIND_POS".equals(normalized)
				|| "DISPUTE".equals(normalized) || normalized.startsWith("LANG_")) {
			// TODO: implement VIEW_DETAILS, FIND_POS, DISPUTE, LANG_xx handlers
			log.info("Received inbound payload={} from {} (TODO handler)", normalized,
					WhatsAppClient.maskMobile(mobile10));
		} else {
			log.debug("Ignored inbound text from {}", WhatsAppClient.maskMobile(mobile10));
		}
	}

	private static String extractPayload(JsonNode m) {
		if (m.has("button")) {
			return m.path("button").path("payload").asText(null);
		}
		if (m.has("interactive")) {
			return m.path("interactive").path("button_reply").path("id").asText(null);
		}
		if (m.has("text")) {
			return m.path("text").path("body").asText(null);
		}
		return null;
	}

	private static String to10Digits(String raw) {
		String digits = raw.replaceAll("\\D+", "");
		if (digits.length() > 10 && digits.startsWith("91")) {
			return digits.substring(digits.length() - 10);
		}
		return digits;
	}

	private static Instant parseUnixTimestamp(String ts) {
		if (ts == null || ts.isBlank()) {
			return Instant.now();
		}
		try {
			return Instant.ofEpochSecond(Long.parseLong(ts.trim()));
		} catch (NumberFormatException e) {
			return Instant.now();
		}
	}
}
