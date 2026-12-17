package com.fortune4.challanrecovery.campaign.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fortune4.challanrecovery.contact.enums.ContactChannel;

/** Placeholder until the voice bot provider is connected. Always reports failure so the journey moves on. */
@Service
public class VoiceSender implements MessageChannelSender {

	private static final Logger log = LoggerFactory.getLogger(VoiceSender.class);

	@Override
	public ContactChannel channel() {
		return ContactChannel.VOICE;
	}

	@Override
	public SendResult send(SendRequest request) {
		log.info("Voice stub clientRef={} (voice provider not connected yet)", request.clientRef());
		return SendResult.failed("Voice provider not connected yet", null);
	}
}
