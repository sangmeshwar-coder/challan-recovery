package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.entity.MessageLog;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.campaign.journey.service.DefaultJourney;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyEngine;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyService;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.MessageLogRepository;
import com.fortune4.challanrecovery.campaign.service.SendingWindow;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

class JourneyEngineTest {

	private static final Instant NOW = Instant.parse("2026-12-14T06:00:00Z");

	private CampaignAudienceRepository audiences;
	private MessageLogRepository messageLogs;
	private JourneyEngine engine;

	@BeforeEach
	void setUp() {
		audiences = mock(CampaignAudienceRepository.class);
		messageLogs = mock(MessageLogRepository.class);
		JourneyService journeys = mock(JourneyService.class);
		when(journeys.frozen(9L)).thenReturn(DefaultJourney.build());
		SendingWindow window = mock(SendingWindow.class);
		when(window.isAllowed(NOW)).thenReturn(true);
		CampaignProperties props = new CampaignProperties(null, null, null, null, null);
		engine = new JourneyEngine(audiences, messageLogs, List.of(), props, journeys, window,
				mock(SyncRunRepository.class));
	}

	private CampaignAudience audienceAt(String node, Instant cycleStart, Instant entered) {
		CampaignAudience a = new CampaignAudience();
		a.setId(1L);
		a.setCampaignId(9L);
		a.setUserId("U1");
		a.setState(AudienceState.PENDING);
		a.setCurrentNodeId(node);
		a.setCycleNo(1);
		a.setCycleStartedAt(cycleStart);
		a.setNodeEnteredAt(entered);
		return a;
	}

	private Citizen citizen(boolean onWhatsApp) {
		Citizen c = new Citizen();
		c.setWhatsappCapable(onWhatsApp);
		c.setMobileValid(true);
		return c;
	}

	private void lastMessage(MessageStatus status) {
		MessageLog m = new MessageLog();
		m.setStatus(status);
		when(messageLogs.findFirstByAudienceIdAndCycleNoOrderByIdDesc(anyLong(), anyInt())).thenReturn(Optional.of(m));
	}

	@Test
	void deliveredSmsGoesToWhatsAppOnDay3() {
		lastMessage(MessageStatus.DELIVERED);
		CampaignAudience a = audienceAt("n_dec_sms", NOW.minus(3, ChronoUnit.DAYS), NOW.minus(3, ChronoUnit.DAYS));
		engine.step(a, citizen(true), NOW);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_d3_wa");
	}

	@Test
	void failedSmsGoesToWhatsAppOnDay1() {
		lastMessage(MessageStatus.FAILED);
		CampaignAudience a = audienceAt("n_dec_sms", NOW, NOW.minus(1, ChronoUnit.HOURS));
		engine.step(a, citizen(true), NOW);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_d1_wa");
		assertThat(a.getNextActionAt()).isEqualTo(NOW.plus(1, ChronoUnit.DAYS));
	}

	@Test
	void failedSmsAndNotOnWhatsAppUsesFallback() {
		lastMessage(MessageStatus.FAILED);
		CampaignAudience a = audienceAt("n_dec_sms", NOW, NOW.minus(1, ChronoUnit.HOURS));
		engine.step(a, citizen(false), NOW);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_amt_500");
	}

	@Test
	void noReportWithin72HoursCountsAsExpired() {
		lastMessage(MessageStatus.SUBMITTED);
		CampaignAudience a = audienceAt("n_dec_sms", NOW.minus(3, ChronoUnit.DAYS), NOW.minus(73, ChronoUnit.HOURS));
		engine.step(a, citizen(true), NOW);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_d1_wa");
	}

	@Test
	void amountDecisionBranchesOnCurrentPendingTotal() {
		when(audiences.pendingPaiseForAudience(1L)).thenReturn(40_000L);
		CampaignAudience a = audienceAt("n_amt_500", NOW, NOW);
		engine.step(a, citizen(true), NOW);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_exit_stop");
	}

	@Test
	void nextCycleExitRestartsAfterGapAndStopsAtMaxCycles() {
		CampaignAudience a = audienceAt("n_cycle_end", NOW, NOW);
		engine.step(a, citizen(true), NOW);
		assertThat(a.getCycleNo()).isEqualTo(2);
		assertThat(a.getCurrentNodeId()).isEqualTo("n_d0_sms");
		assertThat(a.getNextActionAt()).isEqualTo(NOW.plus(30, ChronoUnit.DAYS));

		CampaignAudience last = audienceAt("n_cycle_end", NOW, NOW);
		last.setCycleNo(6);
		engine.step(last, citizen(true), NOW);
		assertThat(last.getState()).isEqualTo(AudienceState.SENT);
	}
}
