package com.fortune4.challanrecovery.channel.whatsapp.service;

import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fortune4.challanrecovery.campaign.service.MessageChannelSender;
import com.fortune4.challanrecovery.channel.whatsapp.client.WhatsAppClient;
import com.fortune4.challanrecovery.channel.whatsapp.config.WhatsAppProperties;
import com.fortune4.challanrecovery.channel.whatsapp.dto.WhatsAppMessageRequest;
import com.fortune4.challanrecovery.contact.enums.ContactChannel;

@Service
public class WhatsAppSender implements MessageChannelSender {

	private final WhatsAppClient client;
	private final WhatsAppProperties props;

	@Value("${whatsapp.test-template-mode:false}")
	private boolean testTemplateMode;

	public WhatsAppSender(WhatsAppClient client, WhatsAppProperties props) {
		this.client = client;
		this.props = props;
	}

	@Override
	public ContactChannel channel() {
		return ContactChannel.WHATSAPP;
	}

	@Override
	public SendResult send(SendRequest request) {
		String to = normalizeToE164India(request.mobile());
		String template = request.templateName() != null && !request.templateName().isBlank() ? request.templateName()
				: props.templateName();

		if (testTemplateMode) {
			String ten = to.length() > 10 ? to.substring(to.length() - 10) : to;
			return client.sendTemplateMessage(request.clientRef(),
					WhatsAppMessageRequest.electricityTest(to, template, "?phone=" + ten));
		}
		String langCode = mapLanguageCode(request.language());
		List<String> params = request.bodyParameters() != null ? request.bodyParameters() : List.of();
		WhatsAppMessageRequest payload = WhatsAppMessageRequest.template(to, template, langCode, params);
		return client.sendTemplateMessage(request.clientRef(), payload);
	}

	public static String normalizeToE164India(String mobile) {
		if (mobile == null) {
			return "";
		}
		String digits = mobile.replaceAll("\\D+", "");
		if (digits.length() == 10) {
			return "91" + digits;
		}
		return digits;
	}

	public static String mapLanguageCode(String language) {
		if (language == null || language.isBlank()) {
			return "en";
		}
		return switch (language.trim().toLowerCase(Locale.ROOT)) {
		case "hi", "hindi" -> "hi";
		case "mr", "marathi" -> "mr";
		default -> "en";
		};
	}
}
