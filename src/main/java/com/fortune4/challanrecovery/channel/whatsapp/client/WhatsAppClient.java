package com.fortune4.challanrecovery.channel.whatsapp.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendResult;
import com.fortune4.challanrecovery.channel.whatsapp.config.WhatsAppProperties;
import com.fortune4.challanrecovery.channel.whatsapp.dto.WhatsAppMessageRequest;
import com.fortune4.challanrecovery.channel.whatsapp.dto.WhatsAppMessageResponse;

@Component
public class WhatsAppClient {

	private static final Logger log = LoggerFactory.getLogger(WhatsAppClient.class);

	private final RestClient restClient;
	private final WhatsAppProperties props;

	public WhatsAppClient(RestClient whatsAppRestClient, WhatsAppProperties props) {
		this.restClient = whatsAppRestClient;
		this.props = props;
	}

	public SendResult sendTemplateMessage(String clientRef, WhatsAppMessageRequest payload) {
		if (props.token() == null || props.token().isBlank()) {
			return SendResult.failed("WhatsApp token not configured", null);
		}
		String uri = "/{version}/{phoneNumberId}/messages";
		try {
			WhatsAppMessageResponse response = restClient.post()
					.uri(uri, props.apiVersion(), props.phoneNumberId())
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + props.token())
					.contentType(MediaType.APPLICATION_JSON)
					.body(payload)
					.retrieve()
					.body(WhatsAppMessageResponse.class);

			String msgId = response != null ? response.firstMessageId() : null;
			if (msgId == null || msgId.isBlank()) {
				return SendResult.failed("Empty message id from WhatsApp API", null);
			}
			log.info("WhatsApp message submitted clientRef={} to={} providerMsgId={}",
					clientRef, maskMobile(payload.to()), msgId);
			return SendResult.submitted(msgId, response.firstWaId(), response.firstMessageStatus());
		} catch (RestClientResponseException ex) {
			Long retryAfter = parseRetryAfter(ex.getResponseHeaders());
			String body = ex.getResponseBodyAsString();
			String reason = "HTTP " + ex.getStatusCode().value() + ": " + truncate(body, 200);
			log.warn("WhatsApp send failed clientRef={} to={} status={} reason={}",
					clientRef, maskMobile(payload.to()), ex.getStatusCode().value(), reason);
			return SendResult.failed(reason, retryAfter);
		} catch (Exception ex) {
			String reason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
			log.warn("WhatsApp send error clientRef={} to={} error={}",
					clientRef, maskMobile(payload.to()), reason);
			return SendResult.failed(truncate(reason, 200), null);
		}
	}

	private static Long parseRetryAfter(HttpHeaders headers) {
		if (headers == null) {
			return null;
		}
		String val = headers.getFirst(HttpHeaders.RETRY_AFTER);
		if (val == null || val.isBlank()) {
			return null;
		}
		try {
			return Long.parseLong(val.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	public static String maskMobile(String mobile) {
		if (mobile == null || mobile.length() <= 4) {
			return "****";
		}
		return mobile.substring(0, 2) + "X".repeat(mobile.length() - 4) + mobile.substring(mobile.length() - 2);
	}

	private static String truncate(String s, int maxLen) {
		if (s == null) {
			return "";
		}
		return s.length() <= maxLen ? s : s.substring(0, maxLen);
	}
}
