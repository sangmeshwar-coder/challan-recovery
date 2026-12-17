package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.AmountOp;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.AmountRule;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.DateOp;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest.DateRule;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.campaign.service.CampaignAudienceService;
import com.fortune4.challanrecovery.campaign.service.CampaignAudienceService.AmountBound;
import com.fortune4.challanrecovery.campaign.service.CampaignAudienceService.DateBound;
import com.fortune4.challanrecovery.common.error.ApiException;

import tools.jackson.databind.ObjectMapper;

class CampaignAudienceRulesTest {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	@Test
	void amountOpBetweenConvertsToInclusivePaiseBounds() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.BETWEEN, 300L, 500L)));
		assertThat(bounds).containsExactly(new AmountBound(30000L, 50000L));
	}

	@Test
	void amountOpEqualsConvertsToExactPaiseBounds() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.EQUALS, 500L, null)));
		assertThat(bounds).containsExactly(new AmountBound(50000L, 50000L));
	}

	@Test
	void amountOpAtLeastConvertsToLowerBoundOnly() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.AT_LEAST, 300L, null)));
		assertThat(bounds).containsExactly(new AmountBound(30000L, null));
	}

	@Test
	void amountOpMoreThanConvertsToPlusOnePaiseLowerBound() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.MORE_THAN, 300L, null)));
		assertThat(bounds).containsExactly(new AmountBound(30001L, null));
	}

	@Test
	void amountOpAtMostConvertsToUpperBoundOnly() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.AT_MOST, 1000L, null)));
		assertThat(bounds).containsExactly(new AmountBound(null, 100000L));
	}

	@Test
	void amountOpLessThanConvertsToMinusOnePaiseUpperBound() {
		List<AmountBound> bounds = CampaignAudienceService.toAmountBounds(
				List.of(new AmountRule(AmountOp.LESS_THAN, 1000L, null)));
		assertThat(bounds).containsExactly(new AmountBound(null, 99999L));
	}

	@Test
	void dateOpBetweenConvertsToHalfOpenIstBounds() {
		LocalDate d1 = LocalDate.of(2026, 11, 1);
		LocalDate d2 = LocalDate.of(2026, 11, 30);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.BETWEEN, d1, d2)));
		assertThat(bounds).containsExactly(new DateBound(istStart(d1), istStart(d2.plusDays(1))));
	}

	@Test
	void dateOpOnConvertsToSingleDayHalfOpenIstBounds() {
		LocalDate d1 = LocalDate.of(2026, 11, 15);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.ON, d1, null)));
		assertThat(bounds).containsExactly(new DateBound(istStart(d1), istStart(d1.plusDays(1))));
	}

	@Test
	void dateOpAfterConvertsToNextDayStartIst() {
		LocalDate d1 = LocalDate.of(2026, 11, 15);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.AFTER, d1, null)));
		assertThat(bounds).containsExactly(new DateBound(istStart(d1.plusDays(1)), null));
	}

	@Test
	void dateOpOnOrAfterConvertsToDayStartIst() {
		LocalDate d1 = LocalDate.of(2026, 11, 15);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.ON_OR_AFTER, d1, null)));
		assertThat(bounds).containsExactly(new DateBound(istStart(d1), null));
	}

	@Test
	void dateOpBeforeConvertsToDayStartExclusiveUpperIst() {
		LocalDate d1 = LocalDate.of(2026, 11, 15);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.BEFORE, d1, null)));
		assertThat(bounds).containsExactly(new DateBound(null, istStart(d1)));
	}

	@Test
	void dateOpOnOrBeforeConvertsToNextDayStartExclusiveUpperIst() {
		LocalDate d1 = LocalDate.of(2026, 11, 15);
		List<DateBound> bounds = CampaignAudienceService.toDateBounds(
				List.of(new DateRule(DateOp.ON_OR_BEFORE, d1, null)));
		assertThat(bounds).containsExactly(new DateBound(null, istStart(d1.plusDays(1))));
	}

	@Test
	void validationRejectsInvalidBetweenRangesAndNegativeValues() {
		assertThatThrownBy(() -> CampaignAudienceService.validateAndNormalizeAmountRules(
				List.of(new AmountRule(AmountOp.BETWEEN, 500L, 300L))))
				.isInstanceOf(ApiException.class);

		assertThatThrownBy(() -> CampaignAudienceService.validateAndNormalizeAmountRules(
				List.of(new AmountRule(AmountOp.AT_LEAST, -1L, null))))
				.isInstanceOf(ApiException.class);

		assertThatThrownBy(() -> CampaignAudienceService.validateAndNormalizeDateRules(
				List.of(new DateRule(DateOp.BETWEEN, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 5)))))
				.isInstanceOf(ApiException.class);
	}

//	@Test
//	void parseFilterLoadsNewRulesAndLegacyDrafts() {
//		CampaignAudienceService svc = new CampaignAudienceService(mock(CampaignRepository.class), new ObjectMapper());
//
//		Campaign modern = new Campaign();
//		modern.setMinPendingPaise(30000L);
//		modern.setFilterJson("""
//				{"amount_rules":[{"op":"EQUALS","value1":500,"value2":null}],
//				 "issued_rules":[{"op":"ON","date1":"2026-11-01","date2":null}]}
//				""");
//		AudiencePreviewRequest modernReq = svc.parseFilter(modern);
//		assertThat(modernReq.amountRules()).containsExactly(new AmountRule(AmountOp.EQUALS, 500L, null));
//		assertThat(modernReq.issuedRules()).containsExactly(new DateRule(DateOp.ON, LocalDate.of(2026, 11, 1), null));
//
//		Campaign legacy = new Campaign();
//		legacy.setMinPendingPaise(30000L);
//		legacy.setFilterJson("{\"min_pending_rupees\":400}");
//		AudiencePreviewRequest legacyReq = svc.parseFilter(legacy);
//		assertThat(legacyReq.amountRules()).containsExactly(new AmountRule(AmountOp.AT_LEAST, 400L, null));
//	}

	private static Instant istStart(LocalDate date) {
		return date.atStartOfDay(IST).toInstant();
	}
}
