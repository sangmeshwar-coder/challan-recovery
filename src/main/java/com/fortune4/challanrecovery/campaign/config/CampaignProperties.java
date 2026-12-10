package com.fortune4.challanrecovery.campaign.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campaign")
public record CampaignProperties(
		SendConfig send,
		FirstStepConfig firstStep,
		SendingConfig sending,
		AttributionConfig attribution) {

	public record SendConfig(boolean enabled) {
	}

	public record FirstStepConfig(String channel) {
	}

	public record SendingConfig(
			int ratePerSecond,
			int startHour,
			int endHour,
			int weeklyCap,
			List<String> holidays) {
	}

	public record AttributionConfig(int windowDays) {
	}

	public CampaignProperties {
		if (send == null) send = new SendConfig(false);
		if (firstStep == null || firstStep.channel() == null) firstStep = new FirstStepConfig("WHATSAPP");
		if (sending == null) sending = new SendingConfig(20, 9, 20, 3, List.of());
		if (attribution == null) attribution = new AttributionConfig(7);
	}
}
