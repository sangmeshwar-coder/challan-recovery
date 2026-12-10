package com.fortune4.challanrecovery.campaign.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.service.CampaignSendService;

@Component
public class CampaignSendScheduler {

	private static final Logger log = LoggerFactory.getLogger(CampaignSendScheduler.class);

	private final CampaignProperties props;
	private final CampaignSendService sendService;

	public CampaignSendScheduler(CampaignProperties props, CampaignSendService sendService) {
		this.props = props;
		this.sendService = sendService;
	}

	@Scheduled(fixedDelay = 60_000)
	public void pollAndSend() {
		if (!props.send().enabled()) {
			return;
		}
		int count = sendService.processDueBatch();
		if (count > 0) {
			log.info("CampaignSendScheduler processed {} due audience row(s)", count);
		}
	}
}
