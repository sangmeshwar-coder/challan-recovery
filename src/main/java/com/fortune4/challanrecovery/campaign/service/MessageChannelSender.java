package com.fortune4.challanrecovery.campaign.service;

import java.util.List;

import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.contact.enums.ContactChannel;

public interface MessageChannelSender {

	record SendRequest(String clientRef, String mobile, String language, String templateName,
			List<String> bodyParameters) {
	}

	record SendResult(String providerMsgId, MessageStatus status, String failureReason, Long retryAfterSeconds,
			String waId, String providerStatus) {

		public static SendResult submitted(String id) {
			return submitted(id, null, null);
		}

		public static SendResult submitted(String id, String waId, String providerStatus) {
			return new SendResult(id, MessageStatus.SUBMITTED, null, null, waId, providerStatus);
		}

		public static SendResult failed(String reason, Long retryAfterSeconds) {
			return new SendResult(null, MessageStatus.FAILED, reason, retryAfterSeconds, null, null);
		}
	}

	ContactChannel channel();

	SendResult send(SendRequest request);
}
