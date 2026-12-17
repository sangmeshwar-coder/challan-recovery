package com.fortune4.challanrecovery.campaign.dto;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AudiencePreviewRequest(
		@JsonAlias("amount_rules") List<AmountRule> amountRules,
		@JsonAlias("min_challan_age_days") Integer minChallanAgeDays,
		@JsonAlias("min_issued_before") LocalDate minIssuedBefore,
		@JsonAlias("issued_rules") List<DateRule> issuedRules,
		List<String> divisions,
		@JsonAlias("vehicle_type") String vehicleType,
		@JsonAlias("offence_code") String offenceCode,
		String language,
		String source,
		@JsonAlias("exclude_invalid_mobile") boolean excludeInvalidMobile,
		@JsonAlias("exclude_dnd") boolean excludeDnd,
		@JsonAlias("exclude_opted_out") boolean excludeOptedOut,
		@JsonAlias("exclude_open_dispute") boolean excludeOpenDispute,
		@JsonAlias("exclude_paid_last48h") boolean excludePaidLast48h,
		@JsonAlias("exclude_holdout5_pct") boolean excludeHoldout5Pct) {

	public enum AmountOp {
		BETWEEN, EQUALS, AT_LEAST, MORE_THAN, AT_MOST, LESS_THAN
	}

	public enum DateOp {
		BETWEEN, ON, AFTER, ON_OR_AFTER, BEFORE, ON_OR_BEFORE
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record AmountRule(AmountOp op, Long value1, Long value2) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record DateRule(DateOp op, LocalDate date1, LocalDate date2) {
	}
}
