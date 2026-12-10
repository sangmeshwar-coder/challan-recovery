package com.fortune4.challanrecovery.campaign.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fortune4.challanrecovery.contact.enums.ContactChannel;

@Service
public class SmsSender implements MessageChannelSender {

	private static final Logger log = LoggerFactory.getLogger(SmsSender.class);

	@Override
	public ContactChannel channel() {
		return ContactChannel.SMS;
	}

	@Override
	public SendResult send(SendRequest request) {
		log.info("SMS stub send clientRef={} (DLT gateway not yet enabled)", request.clientRef());
		return SendResult.failed("SMS gateway stub: not enabled yet", null);
	}
}
