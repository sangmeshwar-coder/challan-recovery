package com.fortune4.challanrecovery.campaign.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "campaign_audience_challan")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CampaignAudienceChallan {

	@Embeddable
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class Id implements Serializable {
		private static final long serialVersionUID = 1L;

		@Column(name = "audience_id", nullable = false)
		private Long audienceId;

		@Column(name = "challan_id", nullable = false)
		private Long challanId;
	}

	@EmbeddedId
	private Id id;

	@Column(name = "amount_paise", nullable = false)
	private long amountPaise;
}
