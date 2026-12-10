package com.fortune4.challanrecovery.campaign.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.entity.MessageLog;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;
import com.fortune4.challanrecovery.campaign.repository.MessageLogRepository;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendRequest;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendResult;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.citizen.repository.CitizenRepository;
import com.fortune4.challanrecovery.contact.enums.ContactChannel;

@Service
public class CampaignSendService {

	private static final Logger log = LoggerFactory.getLogger(CampaignSendService.class);
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final int BATCH_SIZE = 500;
	private static final int MAX_RETRIES = 5;
	private static final int[] RETRY_BACKOFF_MINUTES = { 1, 2, 4, 8, 16 };
	private static final int[] STEP_OFFSETS_DAYS = { 3, 4, 8, 15 };

	private final CampaignRepository campaigns;
	private final CampaignAudienceRepository audiences;
	private final MessageLogRepository messageLogs;
	private final CitizenRepository citizens;
	private final Map<ContactChannel, MessageChannelSender> senders;
	private final CampaignProperties props;

	public CampaignSendService(CampaignRepository campaigns, CampaignAudienceRepository audiences,
			MessageLogRepository messageLogs, CitizenRepository citizens, List<MessageChannelSender> senderList,
			CampaignProperties props) {
		this.campaigns = campaigns;
		this.audiences = audiences;
		this.messageLogs = messageLogs;
		this.citizens = citizens;
		this.senders = senderList.stream()
				.collect(Collectors.toMap(MessageChannelSender::channel, Function.identity(), (a, b) -> a));
		this.props = props;
	}

	@Transactional
	public int processDueBatch() {
		List<CampaignAudience> due = audiences.findDueForSend(BATCH_SIZE);
		if (due.isEmpty()) {
			return 0;
		}

		int processed = 0;
		long minIntervalMs = props.sending().ratePerSecond() > 0 ? Math.max(1L, 1000L / props.sending().ratePerSecond())
				: 0L;

		for (CampaignAudience audience : due) {
			processSingle(audience);
			processed++;
			if (minIntervalMs > 0 && processed < due.size()) {
				try {
					Thread.sleep(minIntervalMs);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		return processed;
	}

	public void processSingle(CampaignAudience audience) {
		if (audience.isHoldout() || audience.getExclusionReason() != null) {
			audience.setState(AudienceState.EXCLUDED);
			audience.setNextActionAt(null);
			audiences.save(audience);
			return;
		}

		Instant now = Instant.now();
		if (!isAllowedSendingWindow(now)) {
			audience.setNextActionAt(nextAllowedWindow(now));
			audiences.save(audience);
			return;
		}

		// Re-check payment status
		if (audiences.countPendingChallansForAudience(audience.getId()) == 0) {
			audience.setState(AudienceState.PAID);
			audience.setNextActionAt(null);
			audiences.save(audience);
			return;
		}

		// Re-check citizen opt-out / DND / mobile validity
		Optional<Citizen> citizenOpt = citizens.findById(audience.getUserId());
		if (citizenOpt.isEmpty() || !citizenOpt.get().isMobileValid() || citizenOpt.get().isOptedOut()
				|| citizenOpt.get().isDndRegistered()) {
			audience.setState(AudienceState.STOPPED);
			audience.setNextActionAt(null);
			audiences.save(audience);
			return;
		}

		// Re-check weekly message cap
		int weeklyCap = props.sending().weeklyCap();
		if (weeklyCap > 0) {
			long sentLast7d = messageLogs.countRecentMessagesForUser(audience.getUserId(),
					now.minus(7, ChronoUnit.DAYS));
			if (sentLast7d >= weeklyCap) {
				audience.setNextActionAt(nextAllowedWindow(now.plus(1, ChronoUnit.DAYS)));
				audiences.save(audience);
				return;
			}
		}

		int step = audience.getCurrentStep();
		ContactChannel channel = resolveChannelForStep(step);
		MessageChannelSender sender = senders.get(channel);
		if (sender == null) {
			log.warn("No sender registered for channel {}", channel);
			return;
		}

		long retryAttempt = messageLogs.countFailedAttempts(audience.getId(), step);
		String clientRef = "CAMP-" + audience.getCampaignId() + "-AUD-" + audience.getId() + "-S" + step
				+ (retryAttempt > 0 ? "-R" + retryAttempt : "");

		Optional<MessageLog> existing = messageLogs.findByClientRef(clientRef);
		if (existing.isPresent()) {
			if (existing.get().getStatus() != MessageStatus.FAILED) {
				advanceStep(audience, now);
				return;
			}
		}

		MessageLog logRow = new MessageLog();
		logRow.setClientRef(clientRef);
		logRow.setAudienceId(audience.getId());
		logRow.setChannel(channel);
		logRow.setStep(step);
		logRow.setStatus(MessageStatus.QUEUED);
		logRow = messageLogs.saveAndFlush(logRow);

		// Transition campaign SCHEDULED -> RUNNING on first send
		campaigns.findById(audience.getCampaignId()).ifPresent(c -> {
			if (c.getStatus() == CampaignStatus.SCHEDULED) {
				c.setStatus(CampaignStatus.RUNNING);
				campaigns.save(c);
			}
		});

		long vehicleCount = audiences.countVehiclesForUser(audience.getUserId());
		String dueRupees = String.valueOf(Math.round(audience.getPendingPaise() / 100.0));
		List<String> params = List.of(String.valueOf(Math.max(1L, vehicleCount)),
				String.valueOf(audience.getChallanCount()), dueRupees,
				"https://challan.local/c/" + audience.getUserId());

		SendResult result = sender
				.send(new SendRequest(clientRef, audience.getMobile(), audience.getLanguage(), null, params));

		if (result.status() == MessageStatus.SUBMITTED) {
			logRow.setStatus(MessageStatus.SUBMITTED);
			logRow.setProviderMsgId(result.providerMsgId());
			logRow.setWaId(result.waId());
			logRow.setProviderStatus(result.providerStatus());
			logRow.setSentAt(now);
			messageLogs.save(logRow);
			advanceStep(audience, now);
		} else {
			logRow.setStatus(MessageStatus.FAILED);
			logRow.setFailureReason(result.failureReason());
			messageLogs.save(logRow);

			long failures = retryAttempt + 1;
			if (failures >= MAX_RETRIES) {
				audience.setState(AudienceState.FAILED);
				audience.setNextActionAt(null);
			} else {
				long delaySec = result.retryAfterSeconds() != null ? result.retryAfterSeconds()
						: RETRY_BACKOFF_MINUTES[(int) Math.min(failures - 1, RETRY_BACKOFF_MINUTES.length - 1)] * 60L;
				audience.setNextActionAt(now.plusSeconds(delaySec));
			}
			audiences.save(audience);
		}
	}

	private void advanceStep(CampaignAudience audience, Instant now) {
		int nextStep = audience.getCurrentStep() + 1;
		audience.setCurrentStep(nextStep);
		if (nextStep - 1 < STEP_OFFSETS_DAYS.length) {
			audience.setNextActionAt(now.plus(STEP_OFFSETS_DAYS[nextStep - 1], ChronoUnit.DAYS));
			audience.setState(AudienceState.PENDING);
		} else {
			audience.setNextActionAt(null);
			audience.setState(AudienceState.SENT);
		}
		audiences.save(audience);
	}

	private ContactChannel resolveChannelForStep(int step) {
		if (step == 0) {
			try {
				return ContactChannel.valueOf(props.firstStep().channel().trim().toUpperCase());
			} catch (IllegalArgumentException e) {
				return ContactChannel.WHATSAPP;
			}
		}
		return switch (step) {
		case 1 -> ContactChannel.WHATSAPP;
		case 2 -> ContactChannel.VOICE;
		default -> ContactChannel.WHATSAPP;
		};
	}

	boolean isAllowedSendingWindow(Instant instant) {
		ZonedDateTime ist = instant.atZone(IST);
		if (ist.getDayOfWeek() == DayOfWeek.SUNDAY) {
			return false;
		}
		List<String> holidays = props.sending().holidays();
		if (holidays != null && holidays.contains(ist.toLocalDate().toString())) {
			return false;
		}
		int hour = ist.getHour();
		return hour >= props.sending().startHour() && hour < props.sending().endHour();
	}

	Instant nextAllowedWindow(Instant from) {
		ZonedDateTime zdt = from.atZone(IST);
		int startHour = props.sending().startHour();
		LocalDate date = zdt.getHour() < startHour ? zdt.toLocalDate() : zdt.toLocalDate().plusDays(1);
		List<String> holidays = props.sending().holidays();
		while (date.getDayOfWeek() == DayOfWeek.SUNDAY || (holidays != null && holidays.contains(date.toString()))) {
			date = date.plusDays(1);
		}
		return date.atTime(startHour, 0).atZone(IST).toInstant();
	}
}
