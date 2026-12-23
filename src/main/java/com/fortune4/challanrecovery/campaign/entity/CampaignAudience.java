package com.fortune4.challanrecovery.campaign.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.campaign.enums.AudienceState;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "campaign_audience")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CampaignAudience {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "campaign_id", nullable = false)
	private Long campaignId;

	@Column(name = "user_id", nullable = false, length = 20)
	private String userId;

	@Column(name = "mobile", length = 15)
	private String mobile;

	@Column(name = "language", length = 30)
	private String language;

	@Column(name = "pending_paise", nullable = false)
	private long pendingPaise;

	@Column(name = "challan_count", nullable = false)
	private int challanCount;

	@Column(name = "is_holdout", nullable = false)
	private boolean holdout;

	@Column(name = "exclusion_reason", length = 30)
	private String exclusionReason;

	@Enumerated(EnumType.STRING)
	@Column(name = "state", nullable = false, length = 20)
	private AudienceState state = AudienceState.PENDING;

	@Column(name = "current_step", nullable = false)
	private int currentStep;

	@Column(name = "next_action_at")
	private Instant nextActionAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;
	
	@Column(name = "current_node_id", length = 40)
	private String currentNodeId;

	@Column(name = "node_entered_at")
	private Instant nodeEnteredAt;

	@Column(name = "cycle_started_at")
	private Instant cycleStartedAt;

	@Column(name = "cycle_no", nullable = false)
	private int cycleNo = 1;

	@Version
	@Column(name = "version", nullable = false)
	private long version;

	@Column(name = "leased_until")
	private Instant leasedUntil;
}
