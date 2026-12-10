package com.fortune4.challanrecovery.channel.whatsapp.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WhatsAppMessageResponse(List<Contact> contacts, List<MessageId> messages) {

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Contact(String input, @JsonProperty("wa_id") String waId) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record MessageId(String id, @JsonProperty("message_status") String messageStatus) {}

	public String firstMessageId() { return messages == null || messages.isEmpty() ? null : messages.get(0).id(); }
	public String firstMessageStatus() { return messages == null || messages.isEmpty() ? null : messages.get(0).messageStatus(); }
	public String firstWaId() { return contacts == null || contacts.isEmpty() ? null : contacts.get(0).waId(); }
}
