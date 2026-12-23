package com.fortune4.challanrecovery.campaign.dto;

import java.io.Serializable;
import java.util.List;

public record AudiencePreviewResponse(
		long finalPeople,
		long totalChallans,
		long totalPendingPaise,
		long estimatedSmsCostPaise,
		long peopleWithUnpaidChallans,
		long peoplePendingAboveMin,
		long peopleAfterAlwaysLeftOut,
		long peopleAfterHoldout,
		long excludedInvalidMobile,
		long excludedDnd,
		long excludedOptedOut,
		long excludedOpenDispute,
		long excludedPaidLast48h,
		long excludedHoldout5Pct,
		List<AmountBandBucket> amountBands) implements Serializable {

	public record AmountBandBucket(String label, long minRupees, long peopleCount, boolean included)
			implements Serializable {
	}
}
