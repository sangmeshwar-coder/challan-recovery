package com.fortune4.challanrecovery.campaign.service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyEngine;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.citizen.repository.CitizenRepository;

/**
 * Picks due audience rows, applies the always-on safety checks (excluded, paid, DND, opt-out),
 * then hands the row to the journey engine. What happens next is decided by the campaign's journey.
 */
@Service
public class CampaignSendService {

	private static final int BATCH_SIZE = 500;

	private final CampaignRepository campaigns;
	private final CampaignAudienceRepository audiences;
	private final CitizenRepository citizens;
	private final CampaignProperties props;
	private final JourneyEngine engine;

	public CampaignSendService(CampaignRepository campaigns, CampaignAudienceRepository audiences,
			CitizenRepository citizens, CampaignProperties props, JourneyEngine engine) {
		this.campaigns = campaigns;
		this.audiences = audiences;
		this.citizens = citizens;
		this.props = props;
		this.engine = engine;
	}

	@Transactional
	public int processDueBatch() {
		List<CampaignAudience> due = audiences.findDueForSend(BATCH_SIZE);
		if (due.isEmpty()) {
			return 0;
		}

		int processed = 0;
		Set<Long> started = new HashSet<>();
		long minIntervalMs = props.sending().ratePerSecond() > 0 ? Math.max(1L, 1000L / props.sending().ratePerSecond())
				: 0L;

		for (CampaignAudience audience : due) {
			if (started.add(audience.getCampaignId())) {
				markRunning(audience.getCampaignId());
			}
			boolean sent = processSingle(audience);
			processed++;
			if (sent && minIntervalMs > 0 && processed < due.size()) {
				try {
					Thread.sleep(minIntervalMs);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		return processed;
	}

	/** Returns true if a message or call was handed to a provider (used for rate limiting). */
	public boolean processSingle(CampaignAudience audience) {
		if (audience.isHoldout() || audience.getExclusionReason() != null) {
			finish(audience, AudienceState.EXCLUDED);
			return false;
		}

		if (audiences.countPendingChallansForAudience(audience.getId()) == 0) {
			finish(audience, AudienceState.PAID);
			return false;
		}

		Optional<Citizen> citizenOpt = citizens.findById(audience.getUserId());
		if (citizenOpt.isEmpty() || !citizenOpt.get().isMobileValid() || citizenOpt.get().isOptedOut()
				|| citizenOpt.get().isDndRegistered()) {
			finish(audience, AudienceState.STOPPED);
			return false;
		}

		return engine.step(audience, citizenOpt.get(), Instant.now());
	}

	private void finish(CampaignAudience audience, AudienceState state) {
		audience.setState(state);
		audience.setNextActionAt(null);
		audiences.save(audience);
	}

	private void markRunning(Long campaignId) {
		campaigns.findById(campaignId).ifPresent(c -> {
			if (c.getStatus() == CampaignStatus.SCHEDULED) {
				c.setStatus(CampaignStatus.RUNNING);
				campaigns.save(c);
			}
		});
	}
}
