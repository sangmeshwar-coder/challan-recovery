package com.fortune4.challanrecovery.campaign.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CampaignRabbitConfig {

	public static final String STEP_QUEUE = "campaign.step";
	public static final String STEP_DLQ = "campaign.step.dlq";
	public static final String LAUNCH_QUEUE = "campaign.launch";

	@Bean
	Queue campaignStepDlq() {
		return QueueBuilder.durable(STEP_DLQ).build();
	}

	@Bean
	Queue campaignStepQueue() {
		return QueueBuilder.durable(STEP_QUEUE)
				.withArgument("x-dead-letter-exchange", "")
				.withArgument("x-dead-letter-routing-key", STEP_DLQ)
				.build();
	}

	@Bean
	Queue campaignLaunchQueue() {
		return QueueBuilder.durable(LAUNCH_QUEUE).build();
	}
}
