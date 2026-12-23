package com.fortune4.challanrecovery.campaign.service;

import java.time.Instant;

import org.springframework.stereotype.Service;

import com.fortune4.challanrecovery.campaign.config.CampaignOverviewLog;
import com.fortune4.challanrecovery.campaign.config.CampaignRunLog;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyEngine;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.citizen.repository.CitizenRepository;

/**
 * Picks due audience rows, applies the always-on safety checks (excluded, paid, DND, opt-out),
 * then hands the row to the journey engine. What happens next is decided by the campaign's journey.
 */
@Service
public class CampaignSendService {

	private final CampaignAudienceRepository audiences;
	private final CitizenRepository citizens;
	private final JourneyEngine engine;

	public CampaignSendService(CampaignAudienceRepository audiences,
			CitizenRepository citizens, JourneyEngine engine) {
		this.audiences = audiences;
		this.citizens = citizens;
		this.engine = engine;
	}

	/** Returns true if a message or call was handed to a provider (used for rate limiting). */
	public boolean processSingle(CampaignAudience audience) {
		if (audience.isHoldout() || audience.getExclusionReason() != null) {
			finish(audience, AudienceState.EXCLUDED,
					audience.isHoldout() ? "holdout (no-reminder group)" : "excluded: " + audience.getExclusionReason());
			return false;
		}

		if (audiences.countPendingChallansForAudience(audience.getId()) == 0) {
			finish(audience, AudienceState.PAID, "no pending challans left");
			return false;
		}

		Citizen c = citizens.findById(audience.getUserId()).orElse(null);
		String stopReason = c == null ? "citizen not found"
				: !c.isMobileValid() ? "invalid mobile"
				: c.isOptedOut() ? "opted out"
				: c.isDndRegistered() ? "DND registered"
				: null;
		if (stopReason != null) {
			finish(audience, AudienceState.STOPPED, stopReason);
			return false;
		}
		return engine.step(audience, c, Instant.now());
	}

	private void finish(CampaignAudience audience, AudienceState state, String reason) {
		audience.setState(state);
		audience.setNextActionAt(null);
		audiences.save(audience);
		CampaignRunLog.finished(audience.getId(), state.name(), reason);
		CampaignOverviewLog.ended(audience.getCampaignId(), audience.getCycleNo(), audience.getCurrentNodeId(),
				state.name());
	}
}
