package com.fortune4.challanrecovery.campaign.journey.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.ValidationError;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;

import tools.jackson.databind.ObjectMapper;

@Service
public class JourneyService {

	private final CampaignRepository campaigns;
	private final ObjectMapper objectMapper;
	private final Map<Long, JourneyDef> frozenCache = new ConcurrentHashMap<>();

	public JourneyService(CampaignRepository campaigns, ObjectMapper objectMapper) {
		this.campaigns = campaigns;
		this.objectMapper = objectMapper;
	}

	/** The saved journey, or the default one if the admin has not edited it yet. */
	public JourneyDef load(Campaign campaign) {
		String json = campaign.getJourneyJson();
		if (json == null || json.isBlank()) {
			return DefaultJourney.build();
		}
		try {
			return objectMapper.readValue(json, JourneyDef.class);
		} catch (RuntimeException e) {
			throw new IllegalStateException("Saved journey of campaign " + campaign.getId() + " cannot be read", e);
		}
	}

	/** Journey of a launched campaign. It never changes after launch, so it is parsed once and cached. */
	public JourneyDef frozen(Long campaignId) {
		JourneyDef cached = frozenCache.get(campaignId);
		if (cached != null) {
			return cached;
		}
		Campaign campaign = find(campaignId);
		JourneyDef def = load(campaign);
		if (campaign.getStatus() != CampaignStatus.DRAFT) {
			frozenCache.put(campaignId, def);
		}
		return def;
	}

	@Transactional(readOnly = true)
	public JourneyDef load(Long campaignId) {
		return load(find(campaignId));
	}

	/** Saves only if valid and the campaign is still a draft. Returns the errors (empty = saved). */
	@Transactional
	public List<ValidationError> save(Long campaignId, JourneyDef def) {
		Campaign campaign = find(campaignId);
		if (campaign.getStatus() != CampaignStatus.DRAFT) {
			throw new IllegalStateException("Journey can only be edited while the campaign is a draft");
		}
		List<ValidationError> errors = JourneyValidator.validate(def);
		if (!errors.isEmpty()) {
			return errors;
		}
		campaign.setJourneyJson(objectMapper.writeValueAsString(def));
		campaigns.save(campaign);
		return List.of();
	}

	/**
	 * Called by launch: validates and freezes the journey into the campaign row. The caller saves
	 * the campaign. Later edits never touch a launched campaign.
	 */
	public JourneyDef snapshotForLaunch(Campaign campaign) {
		JourneyDef def = load(campaign);
		List<ValidationError> errors = JourneyValidator.validate(def);
		if (!errors.isEmpty()) {
			throw new IllegalStateException("Journey is not valid: " + errors.stream()
					.map(e -> (e.nodeId() == null ? "" : e.nodeId() + ": ") + e.message())
					.collect(Collectors.joining("; ")));
		}
		campaign.setJourneyJson(objectMapper.writeValueAsString(def));
		return def;
	}

	private Campaign find(Long id) {
		return campaigns.findById(id).orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + id));
	}
}
