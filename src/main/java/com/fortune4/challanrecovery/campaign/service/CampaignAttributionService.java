package com.fortune4.challanrecovery.campaign.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.PaymentAttributionRepository;

@Service
public class CampaignAttributionService {

	private static final Logger log = LoggerFactory.getLogger(CampaignAttributionService.class);

	private final CampaignAudienceRepository audiences;
	private final PaymentAttributionRepository attributions;
	private final CampaignProperties props;

	public CampaignAttributionService(
			CampaignAudienceRepository audiences,
			PaymentAttributionRepository attributions,
			CampaignProperties props) {
		this.audiences = audiences;
		this.attributions = attributions;
		this.props = props;
	}

	@Transactional
	public void onChallansPaid(List<Long> paidChallanIds) {
		if (paidChallanIds == null || paidChallanIds.isEmpty()) {
			return;
		}
		Long[] ids = paidChallanIds.toArray(Long[]::new);
		int markedPaid = audiences.markPaidWhenAllChallansSettled(ids);
		int windowDays = Math.max(1, props.attribution().windowDays());
		int credited = attributions.attributePaidChallans(ids, windowDays);
		if (markedPaid > 0 || credited > 0) {
			log.info("Payment campaign hook: markedPaid={}, attributedChallans={}", markedPaid, credited);
		}
	}
}
