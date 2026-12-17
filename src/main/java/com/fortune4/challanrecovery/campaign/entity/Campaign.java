package com.fortune4.challanrecovery.campaign.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "campaign")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Campaign {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "name", nullable = false, length = 160)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private CampaignStatus status = CampaignStatus.DRAFT;

	@Column(name = "start_at")
	private Instant startAt;

	@Column(name = "min_pending_paise", nullable = false)
	private long minPendingPaise = 30000L;

	@Column(name = "min_challan_age_days")
	private Integer minChallanAgeDays;

	@Column(name = "divisions_json", columnDefinition = "TEXT")
	private String divisionsJson;

	@Column(name = "extra_filters_json", columnDefinition = "TEXT")
	private String extraFiltersJson;

	@Column(name = "exclusions_json", columnDefinition = "TEXT")
	private String exclusionsJson;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "filter_json", columnDefinition = "jsonb")
	private String filterJson;

	@Column(name = "journey_json", columnDefinition = "TEXT")
	private String journeyJson;

	@Column(name = "bot_call_rules_json", columnDefinition = "TEXT")
	private String botCallRulesJson;

	@Column(name = "data_as_of")
	private Instant dataAsOf;

	@Column(name = "launched_at")
	private Instant launchedAt;

	@Column(name = "estimated_audience", nullable = false)
	private long estimatedAudience;

	@Column(name = "estimated_challans", nullable = false)
	private long estimatedChallans;

	@Column(name = "estimated_pending_paise", nullable = false)
	private long estimatedPendingPaise;

	@Column(name = "created_by", length = 80)
	private String createdBy;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;
	
	@Column(name = "audience_rule_set_id")
	private Long audienceRuleSetId;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(columnDefinition = "jsonb")
	private String audienceRules;

	// getters and setters
}
