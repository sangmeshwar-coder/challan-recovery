package com.fortune4.challanrecovery.campaign.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.fortune4.challanrecovery.campaign.entity.CampaignAudienceChallan;

public interface CampaignAudienceChallanRepository
		extends JpaRepository<CampaignAudienceChallan, CampaignAudienceChallan.Id> {
}
