package com.fortune4.challanrecovery.campaign.dto;

import java.time.LocalDate;
import java.util.List;

public record AudiencePreviewRequest(
		Long minPendingRupees,
		Long maxPendingRupees,
		Integer minChallanAgeDays,
		LocalDate issuedFrom,
		LocalDate issuedTo,
		List<String> divisions,
		String vehicleType,
		String offenceCode,
		String language,
		String source,
		boolean excludeInvalidMobile,
		boolean excludeDnd,
		boolean excludeOptedOut,
		boolean excludeOpenDispute,
		boolean excludePaidLast48h,
		boolean excludeHoldout5Pct) {
}
