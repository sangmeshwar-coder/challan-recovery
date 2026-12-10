package com.fortune4.challanrecovery.channel.whatsapp.dto;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(Include.NON_NULL)
public record WhatsAppMessageRequest(
		@JsonProperty("messaging_product") String messagingProduct,
		String to,
		String type,
		Template template) {

	@JsonInclude(Include.NON_NULL)
	public record Template(String name, Language language, List<Component> components) {
	}

	public record Language(String code) {
	}

	@JsonInclude(Include.NON_NULL)
	public record Component(
			String type,
			@JsonProperty("sub_type") String subType,
			String index,
			List<Parameter> parameters) {
	}

	@JsonInclude(Include.NON_NULL)
	public record Parameter(
			String type,
			@JsonProperty("parameter_name") String parameterName,
			String text) {
	}

	public static WhatsAppMessageRequest template(String to, String templateName, String langCode,
			List<String> params) {
		List<Parameter> bodyParams = params.stream().map(p -> new Parameter("text", null, p)).toList();
		List<Component> components = bodyParams.isEmpty() ? List.of()
				: List.of(new Component("body", null, null, bodyParams));
		return new WhatsAppMessageRequest("whatsapp", to, "template",
				new Template(templateName, new Language(langCode), components));
	}
	
	public static WhatsAppMessageRequest electricityTest(String to, String templateName, String buttonSuffix) {
		String[] v = { "Ajit", "Ajit", "MPKVVCL-458721", "Residential", "Feb 2025 \u2013 Mar 2026",
				"250", "\u20B93500", "22 Mar 2026", "\u20B9150" };
		List<Parameter> body = new ArrayList<>();
		for (int i = 0; i < v.length; i++) {
			body.add(new Parameter("text", "{{" + (i + 1) + "}}", v[i]));
		}
		Component bodyC = new Component("body", null, null, body);
		Component button = new Component("button", "url", "0",
				List.of(new Parameter("text", null, buttonSuffix)));
		return new WhatsAppMessageRequest("whatsapp", to, "template",
				new Template(templateName, new Language("en"), List.of(bodyC, button)));
	}
}
