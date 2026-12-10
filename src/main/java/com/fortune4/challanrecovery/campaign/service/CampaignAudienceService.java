package com.fortune4.challanrecovery.campaign.service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewResponse;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewResponse.AmountBandBucket;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository.AudienceSummaryProjection;
import com.fortune4.challanrecovery.common.error.ApiException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class CampaignAudienceService {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final long SMS_COST_PAISE_PER_MSG = 23L;

	private final CampaignRepository campaigns;
	private final ObjectMapper objectMapper;

	public CampaignAudienceService(CampaignRepository campaigns, ObjectMapper objectMapper) {
		this.campaigns = campaigns;
		this.objectMapper = objectMapper;
	}

	public List<String> getAvailableDivisions() {
		return campaigns.findDistinctDivisions();
	}

	public List<String> getAvailableOffences() {
		return campaigns.findDistinctOffences();
	}

	public List<String> getAvailableLanguages() {
		return campaigns.findDistinctLanguages();
	}

	public List<String> getAvailableSources() {
		return campaigns.findDistinctSources();
	}

	public Instant getLatestSyncTime() {
		return campaigns.findLatestSyncTime();
	}

	@Transactional(readOnly = true)
	public AudiencePreviewResponse previewAudience(AudiencePreviewRequest req) {
		validateFilters(req);
		long minRupees = req.minPendingRupees() != null ? Math.max(0L, req.minPendingRupees()) : 300L;
		long minPaise = minRupees * 100L;
		Long maxRupees = req.maxPendingRupees();
		Long maxPaise = maxRupees != null ? maxRupees * 100L : null;

		Instant now = Instant.now();
		Instant minIssuedAt = req.minChallanAgeDays() != null && req.minChallanAgeDays() > 0
				? now.minus(req.minChallanAgeDays(), ChronoUnit.DAYS)
				: null;
		Instant issuedFrom = toStartOfDayIst(req.issuedFrom());
		Instant issuedTo = req.issuedTo() != null ? toStartOfDayIst(req.issuedTo().plusDays(1)) : null;
		Instant cutoff48h = now.minus(48, ChronoUnit.HOURS);

		boolean filterDivisions = req.divisions() != null && !req.divisions().isEmpty();
		List<String> divisions = filterDivisions ? req.divisions() : List.of("__NONE__");

		AudienceSummaryProjection s = campaigns.computeAudienceSummary(
				minIssuedAt,
				issuedFrom,
				issuedTo,
				blankToNull(req.vehicleType()),
				blankToNull(req.offenceCode()),
				blankToNull(req.language()),
				blankToNull(req.source()),
				filterDivisions,
				divisions,
				cutoff48h,
				minPaise,
				maxPaise,
				req.excludeInvalidMobile(),
				req.excludeDnd(),
				req.excludeOptedOut(),
				req.excludePaidLast48h(),
				req.excludeHoldout5Pct());

		List<AmountBandBucket> bands = List.of(
				new AmountBandBucket("<₹200", 0L, s.getBandLt200(), bandIncluded(0L, 200L, minRupees, maxRupees)),
				new AmountBandBucket("200–299", 200L, s.getBand200(), bandIncluded(200L, 300L, minRupees, maxRupees)),
				new AmountBandBucket("300–499", 300L, s.getBand300(), bandIncluded(300L, 500L, minRupees, maxRupees)),
				new AmountBandBucket("500–999", 500L, s.getBand500(), bandIncluded(500L, 1000L, minRupees, maxRupees)),
				new AmountBandBucket("1k–2k", 1000L, s.getBand1k(), bandIncluded(1000L, 2000L, minRupees, maxRupees)),
				new AmountBandBucket("2k+", 2000L, s.getBand2k(), bandIncluded(2000L, Long.MAX_VALUE, minRupees, maxRupees)));

		return new AudiencePreviewResponse(
				s.getFinalPeople(),
				s.getTotalChallans(),
				s.getTotalPendingPaise(),
				s.getFinalPeople() * SMS_COST_PAISE_PER_MSG,
				s.getPeopleWithUnpaidChallans(),
				s.getPeoplePendingAboveMin(),
				s.getPeopleAfterAlwaysLeftOut(),
				s.getFinalPeople(),
				s.getExcludedInvalidMobile(),
				s.getExcludedDnd(),
				s.getExcludedOptedOut(),
				0L,
				s.getExcludedPaidLast48h(),
				s.getExcludedHoldout(),
				bands);
	}

	@Transactional
	public Campaign saveDraft(Long id, String name, Instant startAt, AudiencePreviewRequest req) {
		Campaign campaign = id != null
				? campaigns.findById(id).orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + id))
				: new Campaign();

		AudiencePreviewResponse preview = previewAudience(req);

		campaign.setName(name != null && !name.isBlank() ? name.trim() : "Untitled recovery campaign");
		campaign.setStatus(CampaignStatus.DRAFT);
		campaign.setStartAt(startAt);
		long minRupees = req.minPendingRupees() != null ? Math.max(0L, req.minPendingRupees()) : 300L;
		campaign.setMinPendingPaise(minRupees * 100L);
		campaign.setMinChallanAgeDays(req.minChallanAgeDays());
		campaign.setDivisionsJson(req.divisions() != null ? String.join(",", req.divisions()) : null);
		campaign.setFilterJson(toJson(req));
		campaign.setExclusionsJson(String.format(
				"{\"invalidMobile\":%b,\"dnd\":%b,\"optedOut\":%b,\"openDispute\":%b,\"paid48h\":%b,\"holdout5Pct\":%b}",
				req.excludeInvalidMobile(), req.excludeDnd(), req.excludeOptedOut(),
				req.excludeOpenDispute(), req.excludePaidLast48h(), req.excludeHoldout5Pct()));
		campaign.setEstimatedAudience(preview.finalPeople());
		campaign.setEstimatedChallans(preview.totalChallans());
		campaign.setEstimatedPendingPaise(preview.totalPendingPaise());

		return campaigns.save(campaign);
	}

	@Transactional
	public Campaign launchCampaign(Long campaignId) {
		Campaign campaign = campaigns.findByIdForUpdate(campaignId)
				.orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + campaignId));
		if (campaign.getStatus() != CampaignStatus.DRAFT) {
			return campaign;
		}

		AudiencePreviewRequest req = parseFilter(campaign);
		validateFilters(req);
		long minRupees = req.minPendingRupees() != null ? Math.max(0L, req.minPendingRupees()) : 300L;
		long minPaise = minRupees * 100L;
		Long maxPaise = req.maxPendingRupees() != null ? req.maxPendingRupees() * 100L : null;

		Instant now = Instant.now();
		Instant minIssuedAt = req.minChallanAgeDays() != null && req.minChallanAgeDays() > 0
				? now.minus(req.minChallanAgeDays(), ChronoUnit.DAYS)
				: null;
		Instant issuedFrom = toStartOfDayIst(req.issuedFrom());
		Instant issuedTo = req.issuedTo() != null ? toStartOfDayIst(req.issuedTo().plusDays(1)) : null;
		Instant cutoff48h = now.minus(48, ChronoUnit.HOURS);
		Instant nextActionAt = campaign.getStartAt() != null ? campaign.getStartAt() : now;

		boolean filterDivisions = req.divisions() != null && !req.divisions().isEmpty();
		List<String> divisions = filterDivisions ? req.divisions() : List.of("__NONE__");

		campaigns.insertAudienceSnapshot(
				campaign.getId(),
				nextActionAt,
				minIssuedAt,
				issuedFrom,
				issuedTo,
				blankToNull(req.vehicleType()),
				blankToNull(req.offenceCode()),
				blankToNull(req.language()),
				blankToNull(req.source()),
				filterDivisions,
				divisions,
				cutoff48h,
				minPaise,
				maxPaise,
				req.excludeInvalidMobile(),
				req.excludeDnd(),
				req.excludeOptedOut(),
				req.excludePaidLast48h(),
				req.excludeHoldout5Pct());

		campaigns.insertAudienceChallans(
				campaign.getId(),
				minIssuedAt,
				issuedFrom,
				issuedTo,
				blankToNull(req.vehicleType()),
				blankToNull(req.offenceCode()),
				blankToNull(req.source()),
				filterDivisions,
				divisions);

		campaign.setStatus(CampaignStatus.SCHEDULED);
		campaign.setLaunchedAt(now);
		return campaigns.save(campaign);
	}

	private AudiencePreviewRequest parseFilter(Campaign campaign) {
		if (campaign.getFilterJson() != null && !campaign.getFilterJson().isBlank()) {
			try {
				return objectMapper.readValue(campaign.getFilterJson(), AudiencePreviewRequest.class);
			} catch (JacksonException ignored) {
			}
		}
		return new AudiencePreviewRequest(
				campaign.getMinPendingPaise() / 100L,
				null,
				campaign.getMinChallanAgeDays(),
				null, null,
				List.of(),
				null, null, null, null,
				true, true, true, true, true, true);
	}

	private static void validateFilters(AudiencePreviewRequest req) {
		long minRupees = req.minPendingRupees() != null ? Math.max(0L, req.minPendingRupees()) : 300L;
		if (req.maxPendingRupees() != null && req.maxPendingRupees() < minRupees) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"maxPendingRupees must be >= minPendingRupees");
		}
		if (req.issuedFrom() != null && req.issuedTo() != null && req.issuedFrom().isAfter(req.issuedTo())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"issuedFrom must be <= issuedTo");
		}
	}

	private static Instant toStartOfDayIst(java.time.LocalDate date) {
		return date == null ? null : date.atStartOfDay(IST).toInstant();
	}

	private static boolean bandIncluded(long bandMin, long bandMaxExclusive, long minRupees, Long maxRupees) {
		boolean aboveMin = bandMaxExclusive == Long.MAX_VALUE || minRupees < bandMaxExclusive;
		boolean belowMax = maxRupees == null || bandMin <= maxRupees;
		return aboveMin && belowMax;
	}

	private String toJson(Object value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JacksonException e) {
			return null;
		}
	}

	private static boolean isHoldout(String holdoutGroup) {
		return holdoutGroup != null && holdoutGroup.toLowerCase().contains("holdout");
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
