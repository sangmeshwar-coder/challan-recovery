package com.fortune4.challanrecovery.campaign.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.config.CampaignOverviewLog;
import com.fortune4.challanrecovery.campaign.config.CampaignRunLog;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.AmountOp;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.AmountRule;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.DateOp;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.DateRule;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewResponse;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewResponse.AmountBandBucket;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository.AudienceSummaryProjection;
import com.fortune4.challanrecovery.channel.whatsapp.client.WhatsAppClient;
import com.fortune4.challanrecovery.common.error.ApiException;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyService;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class CampaignAudienceService {
	
	private static final Logger log = LoggerFactory.getLogger(CampaignAudienceService.class);

	public record AmountBound(Long lo, Long hi) {
	}

	public record DateBound(Instant f, Instant t) {
	}

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final long SMS_COST_PAISE_PER_MSG = 23L;
	private static final int MAX_RULES = 12;

	private final CampaignRepository campaigns;
	private final ObjectMapper objectMapper;
	private final JourneyService journeyService;
	private final CacheManager cacheManager;

	public CampaignAudienceService(CampaignRepository campaigns, ObjectMapper objectMapper,
			JourneyService journeyService, CacheManager cacheManager) {
		this.campaigns = campaigns;
		this.objectMapper = objectMapper;
		this.journeyService = journeyService;
		this.cacheManager = cacheManager;
	}

	@Cacheable("divisions")
	public List<String> getAvailableDivisions() {
		return campaigns.findDistinctDivisions();
	}

	@Cacheable("offences")
	public List<String> getAvailableOffences() {
		return campaigns.findDistinctOffences();
	}

	@Cacheable("languages")
	public List<String> getAvailableLanguages() {
		return campaigns.findDistinctLanguages();
	}

	@Cacheable("sources")
	public List<String> getAvailableSources() {
		return campaigns.findDistinctSources();
	}

	@Cacheable("latestSync")
	public Instant getLatestSyncTime() {
		return campaigns.findLatestSyncTime();
	}

	public Optional<Campaign> findDraft(Long id) {
		return id == null ? Optional.empty() : campaigns.findById(id);
	}

	public String toFilterJson(Campaign campaign) {
		return toJson(parseFilter(campaign));
	}

	@Cacheable(value = "preview", key = "#req")
	@Transactional(readOnly = true)
	public AudiencePreviewResponse previewAudience(AudiencePreviewRequest req) {
		List<AmountRule> amountRules = validateAndNormalizeAmountRules(req.amountRules());
		List<DateRule> dateRules = validateAndNormalizeDateRules(req.issuedRules());

		List<AmountBound> amountBounds = toAmountBounds(amountRules);
		List<DateBound> dateBounds = toDateBounds(dateRules);

		Instant now = Instant.now();
		Instant minIssuedAt = resolveMinIssuedAt(req, now);
		Instant cutoff48h = now.minus(48, ChronoUnit.HOURS);

		boolean filterRanges = !dateBounds.isEmpty();
		String rangesJson = toRangesJson(dateBounds);
		String amountRangesJson = toAmountRangesJson(amountBounds);

		boolean filterDivisions = req.divisions() != null && !req.divisions().isEmpty();
		List<String> divisions = filterDivisions ? req.divisions() : List.of("__NONE__");
		
		campaigns.useLargerWorkMem();   // add this

		AudienceSummaryProjection s = campaigns.computeAudienceSummary(
				minIssuedAt,
				filterRanges,
				rangesJson,
				blankToNull(req.vehicleType()),
				blankToNull(req.offenceCode()),
				blankToNull(req.language()),
				blankToNull(req.source()),
				filterDivisions,
				divisions,
				cutoff48h,
				amountRangesJson,
				req.excludeInvalidMobile(),
				req.excludeDnd(),
				req.excludeOptedOut(),
				req.excludePaidLast48h(),
				req.excludeHoldout5Pct());

		List<AmountBandBucket> bands = List.of(
				new AmountBandBucket("<₹200", 0L, s.getBandLt200(), anyBandOverlap(0L, 19999L, amountBounds)),
				new AmountBandBucket("200–299", 200L, s.getBand200(), anyBandOverlap(20000L, 29999L, amountBounds)),
				new AmountBandBucket("300–499", 300L, s.getBand300(), anyBandOverlap(30000L, 49999L, amountBounds)),
				new AmountBandBucket("500–999", 500L, s.getBand500(), anyBandOverlap(50000L, 99999L, amountBounds)),
				new AmountBandBucket("1k–2k", 1000L, s.getBand1k(), anyBandOverlap(100000L, 199999L, amountBounds)),
				new AmountBandBucket("2k+", 2000L, s.getBand2k(), anyBandOverlap(200000L, null, amountBounds)));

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
	public Campaign saveDraft(Long id, String name, Instant startAt, Long audienceRuleSetId, AudiencePreviewRequest req) {
		String finalName = name != null && !name.isBlank() ? name.trim() : "Untitled recovery campaign";
		String filterJson = toJson(req);
		
		log.info("saveDraft id={} name={} ruleSet={} filter={}", id, finalName, audienceRuleSetId, filterJson);

		Campaign campaign;
		boolean existing;
		if (id != null) {
			campaign = campaigns.findById(id)
					.orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + id));
			existing = true;
		} else {
			campaigns.lockKey(finalName + "|" + filterJson + "|" + audienceRuleSetId);
			Optional<Campaign> same = campaigns.findSameDraft(finalName, filterJson, audienceRuleSetId);
			campaign = same.orElseGet(Campaign::new);
			existing = same.isPresent();
		}
		if (campaign.getStatus() != CampaignStatus.DRAFT) {
			return campaign; // already launched: never turn it back into a draft
		}

		Cache previewCache = cacheManager != null ? cacheManager.getCache("preview") : null;
		AudiencePreviewResponse preview = previewCache != null
				? previewCache.get(req, AudiencePreviewResponse.class)
				: null;
		List<AmountRule> amountRules = validateAndNormalizeAmountRules(req.amountRules());
		long firstVal1 = amountRules.get(0).value1();

		campaign.setName(finalName);
		campaign.setStatus(CampaignStatus.DRAFT);
		campaign.setStartAt(startAt);
		campaign.setMinPendingPaise(firstVal1 * 100L);
		campaign.setMinChallanAgeDays(req.minChallanAgeDays());
		campaign.setDivisionsJson(req.divisions() != null ? String.join(",", req.divisions()) : null);
		campaign.setFilterJson(filterJson);
		campaign.setExclusionsJson(String.format(
				"{\"invalidMobile\":%b,\"dnd\":%b,\"optedOut\":%b,\"openDispute\":%b,\"paid48h\":%b,\"holdout5Pct\":%b}",
				req.excludeInvalidMobile(), req.excludeDnd(), req.excludeOptedOut(),
				req.excludeOpenDispute(), req.excludePaidLast48h(), req.excludeHoldout5Pct()));
		if (preview != null) {
			campaign.setEstimatedAudience(preview.finalPeople());
			campaign.setEstimatedChallans(preview.totalChallans());
			campaign.setEstimatedPendingPaise(preview.totalPendingPaise());
		} else if (!existing) {
			campaign.setEstimatedAudience(0L);
			campaign.setEstimatedChallans(0L);
			campaign.setEstimatedPendingPaise(0L);
		}
		campaign.setAudienceRuleSetId(audienceRuleSetId);

		Campaign saved = campaigns.save(campaign);
		if (existing) {
			campaigns.touch(saved.getId());
		}
		return saved;
	}

	@Transactional
	public Campaign markPreparing(Long campaignId) {
		Campaign campaign = campaigns.findByIdForUpdate(campaignId)
				.orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + campaignId));
		if (campaign.getStatus() != CampaignStatus.DRAFT) {
			throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE",
					"Campaign must be in DRAFT status to launch (current: " + campaign.getStatus() + ")");
		}
		journeyService.snapshotForLaunch(campaign);
		campaign.setStatus(CampaignStatus.PREPARING);
		return campaigns.save(campaign);
	}

	@Transactional
	public void revertPreparingToDraft(Long campaignId) {
		campaigns.revertPreparingToDraft(campaignId);
	}

	@Transactional
	public Campaign launchCampaign(Long campaignId) {
		Campaign campaign = campaigns.findByIdForUpdate(campaignId)
				.orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + campaignId));
		if (campaign.getStatus() != CampaignStatus.PREPARING) {
			return campaign;
		}
		CampaignRunLog.bind(campaignId);
		try {

			AudiencePreviewRequest req = parseFilter(campaign);
			JourneyDef journey = journeyService.frozen(campaignId);
			List<AmountRule> amountRules = validateAndNormalizeAmountRules(req.amountRules());
			List<DateRule> dateRules = validateAndNormalizeDateRules(req.issuedRules());
	
			List<AmountBound> amountBounds = toAmountBounds(amountRules);
			List<DateBound> dateBounds = toDateBounds(dateRules);
	
			Instant now = Instant.now();
			Instant minIssuedAt = resolveMinIssuedAt(req, now);
			Instant cutoff48h = now.minus(48, ChronoUnit.HOURS);
			Instant nextActionAt = campaign.getStartAt() != null ? campaign.getStartAt() : now;
	
			boolean filterRanges = !dateBounds.isEmpty();
			String rangesJson = toRangesJson(dateBounds);
			String amountRangesJson = toAmountRangesJson(amountBounds);
	
			boolean filterDivisions = req.divisions() != null && !req.divisions().isEmpty();
			List<String> divisions = filterDivisions ? req.divisions() : List.of("__NONE__");
	
			campaigns.insertAudienceSnapshot(
					campaign.getId(),
					nextActionAt,
					minIssuedAt,
					filterRanges,
					rangesJson,
					blankToNull(req.vehicleType()),
					blankToNull(req.offenceCode()),
					blankToNull(req.language()),
					blankToNull(req.source()),
					filterDivisions,
					divisions,
					cutoff48h,
					amountRangesJson,
					req.excludeInvalidMobile(),
					req.excludeDnd(),
					req.excludeOptedOut(),
					req.excludePaidLast48h(),
					req.excludeHoldout5Pct());
	
			campaigns.insertAudienceChallans(
					campaign.getId(),
					minIssuedAt,
					filterRanges,
					rangesJson,
					blankToNull(req.vehicleType()),
					blankToNull(req.offenceCode()),
					blankToNull(req.source()),
					filterDivisions,
					divisions);
			campaigns.initJourneyState(campaign.getId(), journey.start());
	
			campaign.setStatus(CampaignStatus.SCHEDULED);
			campaign.setLaunchedAt(now);
			Campaign saved = campaigns.save(campaign);
			CampaignRunLog.launched(saved.getName(), journey.start(), saved.getEstimatedAudience(),
					saved.getEstimatedChallans(), nextActionAt.toString());
			CampaignOverviewLog.launched(saved.getId(), saved.getName(), saved.getEstimatedAudience());
			return saved;
	
		} finally {
			CampaignRunLog.unbind();
		}
	}

	public AudiencePreviewRequest parseFilter(Campaign campaign) {
		if (campaign.getFilterJson() != null && !campaign.getFilterJson().isBlank()) {
			try {
				JsonNode node = objectMapper.readTree(campaign.getFilterJson());
				List<AmountRule> rules = readAmountRules(node);
				if (rules.isEmpty()) {
					rules = mapLegacyAmountRules(node, campaign.getMinPendingPaise() / 100L);
				}
				List<DateRule> dateRules = readDateRules(node);
				if (dateRules.isEmpty()) {
					dateRules = mapLegacyDateRules(node);
				}
				Long ageLong = readLong(node, "min_challan_age_days", "minChallanAgeDays");
				Integer ageDays = ageLong != null ? Integer.valueOf(ageLong.intValue()) : campaign.getMinChallanAgeDays();
				LocalDate minBefore = readDate(node, "min_issued_before", "minIssuedBefore");
				List<String> divisions = readStringList(node, "divisions");
				return new AudiencePreviewRequest(
						rules,
						ageDays,
						minBefore,
						dateRules,
						divisions,
						readText(node, "vehicle_type", "vehicleType"),
						readText(node, "offence_code", "offenceCode"),
						readText(node, "language", "language"),
						readText(node, "source", "source"),
						readBool(node, "exclude_invalid_mobile", "excludeInvalidMobile", true),
						readBool(node, "exclude_dnd", "excludeDnd", true),
						readBool(node, "exclude_opted_out", "excludeOptedOut", true),
						readBool(node, "exclude_open_dispute", "excludeOpenDispute", true),
						readBool(node, "exclude_paid_last48h", "excludePaidLast48h", true),
						readBool(node, "exclude_holdout5_pct", "excludeHoldout5Pct", true));
			} catch (JacksonException ignored) {
			}
		}
		return new AudiencePreviewRequest(
				List.of(new AmountRule(AmountOp.AT_LEAST, campaign.getMinPendingPaise() / 100L, null)),
				campaign.getMinChallanAgeDays(),
				null,
				List.of(),
				List.of(),
				null, null, null, null,
				true, true, true, true, true, true);
	}

	private static List<AmountRule> readAmountRules(JsonNode node) {
		JsonNode arr = node.has("amount_rules") ? node.get("amount_rules") : node.get("amountRules");
		if (arr == null || !arr.isArray()) {
			return List.of();
		}
		List<AmountRule> out = new ArrayList<>();
		for (JsonNode r : arr) {
			String opStr = readText(r, "op", "op");
			if (opStr == null) continue;
			AmountOp op = AmountOp.valueOf(opStr);
			Long v1 = readLong(r, "value1", "value1");
			Long v2 = readLong(r, "value2", "value2");
			out.add(new AmountRule(op, v1, v2));
		}
		return out;
	}

	private static List<DateRule> readDateRules(JsonNode node) {
		JsonNode arr = node.has("issued_rules") ? node.get("issued_rules") : node.get("issuedRules");
		if (arr == null || !arr.isArray()) {
			return List.of();
		}
		List<DateRule> out = new ArrayList<>();
		for (JsonNode r : arr) {
			String opStr = readText(r, "op", "op");
			if (opStr == null) continue;
			DateOp op = DateOp.valueOf(opStr);
			LocalDate d1 = readDate(r, "date1", "date1");
			LocalDate d2 = readDate(r, "date2", "date2");
			out.add(new DateRule(op, d1, d2));
		}
		return out;
	}

	private static String readText(JsonNode node, String snake, String camel) {
		JsonNode v = node.hasNonNull(snake) ? node.get(snake) : (node.hasNonNull(camel) ? node.get(camel) : null);
		return v != null && !v.asText().isBlank() ? v.asText() : null;
	}

	private static boolean readBool(JsonNode node, String snake, String camel, boolean fallback) {
		JsonNode v = node.hasNonNull(snake) ? node.get(snake) : (node.hasNonNull(camel) ? node.get(camel) : null);
		return v != null ? v.asBoolean(fallback) : fallback;
	}

	private static List<String> readStringList(JsonNode node, String key) {
		JsonNode arr = node.get(key);
		if (arr == null || !arr.isArray()) {
			return List.of();
		}
		List<String> out = new ArrayList<>();
		for (JsonNode item : arr) {
			if (!item.isNull() && !item.asText().isBlank()) {
				out.add(item.asText());
			}
		}
		return out;
	}

	private static List<AmountRule> mapLegacyAmountRules(JsonNode node, long fallbackMin) {
		JsonNode rangesNode = node.has("amount_ranges") ? node.get("amount_ranges") : node.get("amountRanges");
		if (rangesNode != null && rangesNode.isArray() && !rangesNode.isEmpty()) {
			List<AmountRule> out = new ArrayList<>();
			for (JsonNode r : rangesNode) {
				Long min = readLong(r, "min_rupees", "minRupees");
				Long max = readLong(r, "max_rupees", "maxRupees");
				long v1 = min != null ? Math.max(0L, min) : 0L;
				out.add(max != null
						? new AmountRule(AmountOp.BETWEEN, v1, max)
						: new AmountRule(AmountOp.AT_LEAST, v1, null));
			}
			return out;
		}
		Long legacyMin = readLong(node, "min_pending_rupees", "minPendingRupees");
		Long legacyMax = readLong(node, "max_pending_rupees", "maxPendingRupees");
		long v1 = legacyMin != null ? Math.max(0L, legacyMin) : fallbackMin;
		return List.of(legacyMax != null
				? new AmountRule(AmountOp.BETWEEN, v1, legacyMax)
				: new AmountRule(AmountOp.AT_LEAST, v1, null));
	}

	private static List<DateRule> mapLegacyDateRules(JsonNode node) {
		JsonNode rangesNode = node.has("issued_ranges") ? node.get("issued_ranges") : node.get("issuedRanges");
		if (rangesNode != null && rangesNode.isArray() && !rangesNode.isEmpty()) {
			List<DateRule> out = new ArrayList<>();
			for (JsonNode r : rangesNode) {
				LocalDate from = readDate(r, "from", "from");
				LocalDate to = readDate(r, "to", "to");
				if (from != null && to != null) {
					out.add(new DateRule(DateOp.BETWEEN, from, to));
				}
			}
			return out;
		}
		LocalDate from = readDate(node, "issued_from", "issuedFrom");
		LocalDate to = readDate(node, "issued_to", "issuedTo");
		if (from != null && to != null) {
			return List.of(new DateRule(DateOp.BETWEEN, from, to));
		}
		return List.of();
	}

	public static List<AmountRule> validateAndNormalizeAmountRules(List<AmountRule> raw) {
		if (raw == null) {
			return List.of(new AmountRule(AmountOp.AT_LEAST, 300L, null));
		}
		if (raw.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"At least one amount rule is required");
		}
		if (raw.size() > MAX_RULES) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"At most " + MAX_RULES + " amount rules are allowed");
		}
		List<AmountRule> out = new ArrayList<>(raw.size());
		for (AmountRule r : raw) {
			if (r == null || r.op() == null) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"Amount rule operator is required");
			}
			if (r.value1() == null || r.value1() < 0) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"Amount value1 must be >= 0");
			}
			if (r.op() == AmountOp.BETWEEN) {
				if (r.value2() == null || r.value2() < r.value1()) {
					throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
							"Amount value2 must be >= value1 for BETWEEN");
				}
				out.add(r);
			} else {
				out.add(new AmountRule(r.op(), r.value1(), null));
			}
		}
		return out;
	}

	public static List<DateRule> validateAndNormalizeDateRules(List<DateRule> raw) {
		if (raw == null || raw.isEmpty()) {
			return List.of();
		}
		List<DateRule> out = new ArrayList<>(raw.size());
		for (DateRule r : raw) {
			if (r == null || (r.date1() == null && r.date2() == null)) {
				continue;
			}
			if (r.op() == null) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"Date rule operator is required");
			}
			if (r.date1() == null) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
						"date1 is required for date rule");
			}
			if (r.op() == DateOp.BETWEEN) {
				if (r.date2() == null || r.date2().isBefore(r.date1())) {
					throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
							"date2 must be >= date1 for BETWEEN");
				}
				out.add(r);
			} else {
				out.add(new DateRule(r.op(), r.date1(), null));
			}
		}
		if (out.size() > MAX_RULES) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
					"At most " + MAX_RULES + " date rules are allowed");
		}
		return out;
	}

	public static List<AmountBound> toAmountBounds(List<AmountRule> rules) {
		List<AmountBound> bounds = new ArrayList<>(rules.size());
		for (AmountRule r : rules) {
			long a = r.value1() * 100L;
			bounds.add(switch (r.op()) {
			case BETWEEN -> new AmountBound(a, r.value2() * 100L);
			case EQUALS -> new AmountBound(a, a);
			case AT_LEAST -> new AmountBound(a, null);
			case MORE_THAN -> new AmountBound(a + 1L, null);
			case AT_MOST -> new AmountBound(null, a);
			case LESS_THAN -> new AmountBound(null, a - 1L);
			});
		}
		return bounds;
	}

	public static List<DateBound> toDateBounds(List<DateRule> rules) {
		List<DateBound> bounds = new ArrayList<>(rules.size());
		for (DateRule r : rules) {
			LocalDate d1 = r.date1();
			LocalDate d2 = r.date2();
			bounds.add(switch (r.op()) {
			case BETWEEN -> new DateBound(startOfDayIst(d1), startOfDayIst(d2.plusDays(1)));
			case ON -> new DateBound(startOfDayIst(d1), startOfDayIst(d1.plusDays(1)));
			case AFTER -> new DateBound(startOfDayIst(d1.plusDays(1)), null);
			case ON_OR_AFTER -> new DateBound(startOfDayIst(d1), null);
			case BEFORE -> new DateBound(null, startOfDayIst(d1));
			case ON_OR_BEFORE -> new DateBound(null, startOfDayIst(d1.plusDays(1)));
			});
		}
		return bounds;
	}

	private static Instant startOfDayIst(LocalDate date) {
		return date.atStartOfDay(IST).toInstant();
	}

	private static Instant resolveMinIssuedAt(AudiencePreviewRequest req, Instant now) {
		if (req.minIssuedBefore() != null) {
			return req.minIssuedBefore().atTime(23, 59, 59, 999_999_999).atZone(IST).toInstant();
		}
		if (req.minChallanAgeDays() != null && req.minChallanAgeDays() > 0) {
			return now.minus(req.minChallanAgeDays(), ChronoUnit.DAYS);
		}
		return null;
	}

	private String toRangesJson(List<DateBound> bounds) {
		if (bounds.isEmpty()) {
			return "[]";
		}
		List<Map<String, Object>> items = new ArrayList<>(bounds.size());
		for (DateBound b : bounds) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("f", b.f() != null ? b.f().toString() : null);
			m.put("t", b.t() != null ? b.t().toString() : null);
			items.add(m);
		}
		return toJson(items);
	}

	private String toAmountRangesJson(List<AmountBound> bounds) {
		List<Map<String, Object>> items = new ArrayList<>(bounds.size());
		for (AmountBound b : bounds) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("lo", b.lo());
			m.put("hi", b.hi());
			items.add(m);
		}
		return toJson(items);
	}

	private static boolean anyBandOverlap(long bandMinPaise, Long bandMaxPaiseInclusive, List<AmountBound> bounds) {
		for (AmountBound b : bounds) {
			boolean belowHi = b.hi() == null || bandMinPaise <= b.hi();
			boolean aboveLo = b.lo() == null || bandMaxPaiseInclusive == null || bandMaxPaiseInclusive >= b.lo();
			if (belowHi && aboveLo) {
				return true;
			}
		}
		return false;
	}

	private static Long readLong(JsonNode node, String snake, String camel) {
		JsonNode v = node.hasNonNull(snake) ? node.get(snake) : (node.hasNonNull(camel) ? node.get(camel) : null);
		return v != null ? v.asLong() : null;
	}

	private static LocalDate readDate(JsonNode node, String snake, String camel) {
		JsonNode v = node.hasNonNull(snake) ? node.get(snake) : (node.hasNonNull(camel) ? node.get(camel) : null);
		return v != null && !v.asText().isBlank() ? LocalDate.parse(v.asText()) : null;
	}

	private String toJson(Object value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JacksonException e) {
			return null;
		}
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}