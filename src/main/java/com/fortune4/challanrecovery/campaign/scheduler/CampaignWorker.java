package com.fortune4.challanrecovery.campaign.scheduler;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fortune4.challanrecovery.campaign.config.CampaignOverviewLog;
import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.config.CampaignRabbitConfig;
import com.fortune4.challanrecovery.campaign.config.CampaignRunLog;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.campaign.service.CampaignAudienceService;
import com.fortune4.challanrecovery.campaign.service.CampaignSendService;

@Component
public class CampaignWorker {

	private static final Logger log = LoggerFactory.getLogger(CampaignWorker.class);

	private final CampaignRepository campaigns;
	private final CampaignAudienceRepository audiences;
	private final CampaignSendService sendService;
	private final CampaignAudienceService audienceService;
	private final CampaignProperties props;
	private final StringRedisTemplate redis;
	private final TransactionTemplate tx;

	public CampaignWorker(
			CampaignRepository campaigns,
			CampaignAudienceRepository audiences,
			CampaignSendService sendService,
			CampaignAudienceService audienceService,
			CampaignProperties props,
			StringRedisTemplate redis,
			TransactionTemplate tx) {
		this.campaigns = campaigns;
		this.audiences = audiences;
		this.sendService = sendService;
		this.audienceService = audienceService;
		this.props = props;
		this.redis = redis;
		this.tx = tx;
	}

	@RabbitListener(queues = CampaignRabbitConfig.STEP_QUEUE)
	public void onStep(String idStr) {
		Long audienceId = Long.valueOf(idStr.trim());
		boolean bound = false;
		try {
			CampaignAudience audience = audiences.findById(audienceId).orElse(null);
			if (audience == null) {
				return;
			}
			Instant now = Instant.now();
			if (audience.getState() != AudienceState.PENDING
					|| audience.getNextActionAt() == null
					|| audience.getNextActionAt().isAfter(now)) {
				return;
			}

			Long campaignId = audience.getCampaignId();
			CampaignRunLog.bind(campaignId);
			bound = true;

			Integer marked = tx.execute(s -> campaigns.markRunning(campaignId));
			if (marked != null && marked > 0) {
				CampaignRunLog.running();
			}

			boolean running = campaigns.findById(campaignId)
					.map(c -> c.getStatus() == CampaignStatus.RUNNING)
					.orElse(false);
			if (!running) {
				return;
			}

			boolean sent = sendService.processSingle(audience);
			CampaignOverviewLog.flush();

			if (sent) {
				paceGlobal();
			}
		} finally {
			if (bound) {
				CampaignRunLog.unbind();
			}
			tx.executeWithoutResult(s -> audiences.release(audienceId));
		}
	}

	@RabbitListener(queues = CampaignRabbitConfig.LAUNCH_QUEUE, concurrency = "1")
	public void onLaunch(String idStr) {
		Long campaignId = Long.valueOf(idStr.trim());
		try {
			audienceService.launchCampaign(campaignId);
		} catch (Exception e) {
			log.error("Campaign {} launch failed; reverting to DRAFT if still PREPARING", campaignId, e);
			audienceService.revertPreparingToDraft(campaignId);
			throw e;
		}
	}

	private void paceGlobal() {
		int rate = props.sending().ratePerSecond();
		if (rate <= 0) {
			return;
		}
		while (true) {
			long epochSec = Instant.now().getEpochSecond();
			String key = "campaign:rate:" + epochSec;
			Long count = redis.opsForValue().increment(key);
			if (count != null && count == 1L) {
				redis.expire(key, Duration.ofSeconds(2));
			}
			if (count == null || count <= rate) {
				return;
			}
			try {
				Thread.sleep(50L);
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}
}
