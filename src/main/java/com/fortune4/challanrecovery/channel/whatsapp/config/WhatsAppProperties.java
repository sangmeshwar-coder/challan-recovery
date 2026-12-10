package com.fortune4.challanrecovery.channel.whatsapp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "whatsapp")
public record WhatsAppProperties(
		String baseUrl,
		String apiVersion,
		String phoneNumberId,
		String token,
		String appSecret,
		String verifyToken,
		String templateName) {

	public WhatsAppProperties {
		if (baseUrl == null || baseUrl.isBlank()) baseUrl = "https://graph.facebook.com";
		if (apiVersion == null || apiVersion.isBlank()) apiVersion = "v17.0";
		if (phoneNumberId == null || phoneNumberId.isBlank()) phoneNumberId = "651300701403441";
		if (templateName == null || templateName.isBlank()) templateName = "challan_reminder";
	}
}
