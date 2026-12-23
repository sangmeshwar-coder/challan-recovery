package com.fortune4.challanrecovery.campaign.scheduler;

import java.util.List;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.config.CampaignRabbitConfig;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;

@Component
public class CampaignSendScheduler {

	private static final Logger log = LoggerFactory.getLogger(CampaignSendScheduler.class);
	private static final int MAX_QUEUE_DEPTH = 1000;
	private static final int LEASE_LIMIT = 1000;

	private final CampaignProperties props;
	private final CampaignAudienceRepository audiences;
	private final AmqpAdmin amqpAdmin;
	private final RabbitTemplate rabbitTemplate;
	private final TransactionTemplate tx;

	public CampaignSendScheduler(
			CampaignProperties props,
			CampaignAudienceRepository audiences,
			AmqpAdmin amqpAdmin,
			RabbitTemplate rabbitTemplate,
			TransactionTemplate tx) {
		this.props = props;
		this.audiences = audiences;
		this.amqpAdmin = amqpAdmin;
		this.rabbitTemplate = rabbitTemplate;
		this.tx = tx;
	}

	@Scheduled(fixedDelay = 5_000)
	public void pollAndSend() {
		if (!props.send().enabled()) {
			return;
		}
		Properties queueProps = amqpAdmin.getQueueProperties(CampaignRabbitConfig.STEP_QUEUE);
		if (queueProps != null) {
			Object countObj = queueProps.get(RabbitAdmin.QUEUE_MESSAGE_COUNT);
			if (countObj instanceof Number n && n.intValue() > MAX_QUEUE_DEPTH) {
				return;
			}
		}
		List<Long> ids = tx.execute(s -> audiences.leaseDue(LEASE_LIMIT));
		if (ids == null || ids.isEmpty()) {
			return;
		}
		for (Long id : ids) {
			rabbitTemplate.convertAndSend(CampaignRabbitConfig.STEP_QUEUE, String.valueOf(id));
		}
		log.info("CampaignSendScheduler leased and queued {} audience row(s)", ids.size());
	}
}
