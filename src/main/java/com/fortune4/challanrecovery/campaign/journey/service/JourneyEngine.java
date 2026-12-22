package com.fortune4.challanrecovery.campaign.journey.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.campaign.config.CampaignOverviewLog;
import com.fortune4.challanrecovery.campaign.config.CampaignProperties;
import com.fortune4.challanrecovery.campaign.config.CampaignRunLog;
import com.fortune4.challanrecovery.campaign.entity.CampaignAudience;
import com.fortune4.challanrecovery.campaign.entity.MessageLog;
import com.fortune4.challanrecovery.campaign.enums.AudienceState;
import com.fortune4.challanrecovery.campaign.enums.MessageStatus;
import com.fortune4.challanrecovery.campaign.journey.dto.Branch;
import com.fortune4.challanrecovery.campaign.journey.dto.Condition;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeDef;
import com.fortune4.challanrecovery.campaign.journey.enums.CondOp;
import com.fortune4.challanrecovery.campaign.journey.enums.ExitKind;
import com.fortune4.challanrecovery.campaign.journey.enums.FallbackCause;
import com.fortune4.challanrecovery.campaign.journey.enums.NodeType;
import com.fortune4.challanrecovery.campaign.journey.enums.StatusCode;
import com.fortune4.challanrecovery.campaign.repository.CampaignAudienceRepository;
import com.fortune4.challanrecovery.campaign.repository.MessageLogRepository;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendRequest;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendResult;
import com.fortune4.challanrecovery.campaign.service.SendingWindow;
import com.fortune4.challanrecovery.citizen.entity.Citizen;
import com.fortune4.challanrecovery.contact.enums.ContactChannel;
import com.fortune4.challanrecovery.imports.entity.SyncRun;
import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;
import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;

/**
 * Runs one audience row one step through its campaign's journey. Each call does one thing:
 * send, decide, wait, or exit, then records where the person goes next and when.
 * Payment, DND and opt-out checks are done before this is called.
 */
@Component
public class JourneyEngine {

	private static final Logger log = LoggerFactory.getLogger(JourneyEngine.class);

	private static final int MAX_RETRIES = 5;
	private static final int[] RETRY_BACKOFF_MINUTES = { 1, 2, 4, 8, 16 };
	private static final Duration STATUS_POLL = Duration.ofMinutes(10);
	private static final Duration SYNC_RECHECK = Duration.ofMinutes(30);
	private static final Duration NO_SENDER_RECHECK = Duration.ofMinutes(15);
	private static final String PAYMENT_SOURCE = "payments";

	/** Test-only: 1440 turns 1 day into 1 minute. Keep at 1 in production. */
	@Value("${campaign.journey.time-divisor:1}")
	private long timeDivisor;

	/** Where the last message of the cycle stands, as seen by a status decision. */
	enum MsgState {
		PENDING, FAILED, EXPIRED, DELIVERED, READ
	}

	private final CampaignAudienceRepository audiences;
	private final MessageLogRepository messageLogs;
	private final Map<ContactChannel, MessageChannelSender> senders;
	private final CampaignProperties props;
	private final JourneyService journeys;
	private final SendingWindow window;
	private final SyncRunRepository syncRuns;

	public JourneyEngine(CampaignAudienceRepository audiences, MessageLogRepository messageLogs,
			List<MessageChannelSender> senderList, CampaignProperties props, JourneyService journeys,
			SendingWindow window, SyncRunRepository syncRuns) {
		this.audiences = audiences;
		this.messageLogs = messageLogs;
		this.senders = senderList.stream()
				.collect(Collectors.toMap(MessageChannelSender::channel, Function.identity(), (a, b) -> a));
		this.props = props;
		this.journeys = journeys;
		this.window = window;
		this.syncRuns = syncRuns;
	}

	private Duration scaled(Duration d) {
		return timeDivisor > 1 ? d.dividedBy(timeDivisor) : d;
	}

	/** Channel recorded in message_log: what the journey step is, not which provider carried it. */
	private static ContactChannel logicalChannel(NodeType t) {
		return switch (t) {
		case WHATSAPP -> ContactChannel.WHATSAPP;
		case BOT_CALL -> ContactChannel.VOICE;
		default -> ContactChannel.SMS;
		};
	}

	/** Returns true if a message or call was handed to a provider. */
	public boolean step(CampaignAudience a, Citizen citizen, Instant now) {
		JourneyDef j = journeys.frozen(a.getCampaignId());

		if (a.getCurrentNodeId() == null) {
			if (a.getCurrentStep() != 0) {
				log.warn("Audience {} was started before journeys existed; stopping it", a.getId());
				a.setState(AudienceState.STOPPED);
				a.setNextActionAt(null);
				audiences.save(a);
				CampaignRunLog.finished(a.getId(), "STOPPED", "started before journeys existed");
				return false;
			}
			a.setCurrentNodeId(j.start());
			CampaignOverviewLog.entered(a.getCampaignId(), a.getCycleNo(), j.start());
			a.setNodeEnteredAt(now);
			if (a.getCycleStartedAt() == null) {
				a.setCycleStartedAt(now);
			}
		}

		NodeDef node = j.node(a.getCurrentNodeId());
		if (node == null) {
			CampaignRunLog.finished(a.getId(), "FAILED", "journey step '" + a.getCurrentNodeId() + "' not found");
			fail(a, "Journey step '" + a.getCurrentNodeId() + "' not found");
			return false;
		}
		CampaignRunLog.node(a.getId(), node.id(), node.type().name(), "mobile=" + CampaignRunLog.mask(citizen.getMobile()));

		switch (node.type()) {
		case SMS, WHATSAPP, BOT_CALL -> {
			return send(a, citizen, j, node, now);
		}
		case WAIT -> moveTo(a, j, node.next(), null, now);
		case DECISION -> decide(a, citizen, j, node, now);
		case EXIT -> exit(a, j, node, now);
		}
		return false;
	}

	// ---------- send ----------

	private boolean send(CampaignAudience a, Citizen citizen, JourneyDef j, NodeDef node, Instant now) {
		ContactChannel channel = channelFor(node.type());

		if (node.type() == NodeType.WHATSAPP && !citizen.isWhatsappCapable()) {
			CampaignRunLog.event(a.getId(), "SKIP", "node=" + node.id() + " not on WhatsApp");
			CampaignOverviewLog.skipped(a.getCampaignId(), a.getCycleNo(), node.id());
			moveTo(a, j, node.next(), null, now);
			return false;
		}
		if (!window.isAllowed(now)) {
			Instant next = window.nextAllowed(now);
			CampaignRunLog.event(a.getId(), "DEFER", "node=" + node.id() + " outside sending hours until " + next);
			CampaignOverviewLog.deferred(a.getCampaignId(), a.getCycleNo(), node.id());
			defer(a, next);
			return false;
		}
		int weeklyCap = props.sending().weeklyCap();
		if (weeklyCap > 0 && messageLogs.countRecentMessagesForUser(a.getUserId(),
				now.minus(scaled(Duration.ofDays(7)))) >= weeklyCap) {
			Instant next = window.nextAllowed(now.plus(scaled(Duration.ofDays(1))));
			CampaignRunLog.event(a.getId(), "DEFER", "node=" + node.id() + " weekly cap reached until " + next);
			CampaignOverviewLog.deferred(a.getCampaignId(), a.getCycleNo(), node.id());
			defer(a, next);
			return false;
		}
		MessageChannelSender sender = senders.get(channel);
		if (sender == null) {
			log.warn("No sender registered for channel {}", channel);
			CampaignRunLog.event(a.getId(), "DEFER", "node=" + node.id() + " no sender for " + channel);
			defer(a, now.plus(NO_SENDER_RECHECK));
			return false;
		}

		int cycle = a.getCycleNo();
		long failedBefore = messageLogs.countFailedAttemptsForNode(a.getId(), node.id(), cycle);
		String clientRef = "CAMP-" + a.getCampaignId() + "-AUD-" + a.getId() + "-" + node.id() + "-C" + cycle
				+ (failedBefore > 0 ? "-R" + failedBefore : "");

		if (messageLogs.findByClientRef(clientRef).isPresent()) {
			CampaignRunLog.event(a.getId(), "SKIP", "node=" + node.id() + " already sent ref=" + clientRef);
			moveTo(a, j, node.next(), null, now);
			return false;
		}

		MessageLog row = new MessageLog();
		row.setClientRef(clientRef);
		row.setAudienceId(a.getId());
		row.setChannel(logicalChannel(node.type()));
		row.setStep(Math.max(0, j.nodes().indexOf(node)));
		row.setNodeId(node.id());
		row.setCycleNo(cycle);
		row.setStatus(MessageStatus.QUEUED);
		row = messageLogs.saveAndFlush(row);
		

		long vehicleCount = audiences.countVehiclesForUser(a.getUserId());
		String dueRupees = String.valueOf(Math.round(a.getPendingPaise() / 100.0));
		List<String> params = List.of(String.valueOf(Math.max(1L, vehicleCount)), String.valueOf(a.getChallanCount()),
				dueRupees, "https://challan.local/c/" + a.getUserId());

		// Template comes from the provider settings until the Templates module exists.
		SendResult result = sender.send(new SendRequest(clientRef, a.getMobile(), a.getLanguage(), null, params));

		if (result.status() == MessageStatus.SUBMITTED) {
			row.setStatus(MessageStatus.SUBMITTED);
			row.setProviderMsgId(result.providerMsgId());
			row.setWaId(result.waId());
			row.setProviderStatus(result.providerStatus());
			row.setSentAt(now);
			messageLogs.save(row);
			CampaignRunLog.step(node.id(), channel.name(), a.getId(), a.getUserId(), a.getMobile(), result.providerMsgId());
			CampaignOverviewLog.sent(a.getCampaignId(), a.getCycleNo(), node.id());
			moveTo(a, j, node.next(), null, now);
			return true;
		}

		row.setStatus(MessageStatus.FAILED);
		row.setFailureReason(result.failureReason());
		messageLogs.save(row);
		
		long failures = failedBefore + 1;
		CampaignOverviewLog.failedAttempt(a.getCampaignId(), a.getCycleNo(), node.id(), failures >= MAX_RETRIES);
		CampaignRunLog.failed(node.id(), channel.name(), a.getId(), a.getMobile(),
				result.failureReason() + " (attempt " + failures + "/" + MAX_RETRIES + ")");

		if (failures >= MAX_RETRIES) {
			log.warn("Step {} failed {} times for audience {}; continuing the journey", node.id(), failures, a.getId());
			moveTo(a, j, node.next(), null, now);
		} else {
			long delaySec = result.retryAfterSeconds() != null ? result.retryAfterSeconds()
					: RETRY_BACKOFF_MINUTES[(int) Math.min(failures - 1, RETRY_BACKOFF_MINUTES.length - 1)] * 60L;
			defer(a, now.plus(scaled(Duration.ofSeconds(delaySec))));
		}
		return false;
	}

	/** Which sender carries the step. */
	private ContactChannel channelFor(NodeType type) {
		return switch (type) {
		case WHATSAPP -> ContactChannel.WHATSAPP;
		case BOT_CALL -> ContactChannel.VOICE;
		default -> smsChannel();
		};
	}

	/** SMS steps use campaign.first-step.channel (WHATSAPP while there is no SMS gateway). */
	private ContactChannel smsChannel() {
		try {
			return ContactChannel.valueOf(props.firstStep().channel().trim().toUpperCase());
		} catch (IllegalArgumentException e) {
			return ContactChannel.WHATSAPP;
		}
	}

	// ---------- decisions ----------

	private void decide(CampaignAudience a, Citizen citizen, JourneyDef j, NodeDef node, Instant now) {
		boolean statusType = isStatusDecision(node);
		Branch chosen;
		String why;

		if (statusType) {
			if (Boolean.TRUE.equals(node.config().checkPaymentSync()) && paymentSyncStale(now)) {
				CampaignRunLog.event(a.getId(), "DEFER", "node=" + node.id() + " payment sync stale, recheck");
				defer(a, now.plus(scaled(SYNC_RECHECK)));
				return;
			}
			Instant deadline = deadline(a, node, now);
			MsgState state = messageState(a, node, now, deadline);
			if (state == MsgState.PENDING) {
				Instant next = now.plus(scaled(STATUS_POLL));
				defer(a, next.isAfter(deadline) ? deadline : next);
				return;
			}
			chosen = firstStatusMatch(node, state);
			why = "messageState=" + state;
		} else {
			chosen = firstFieldMatch(a, node);
			why = "fieldRule";
		}

		if (chosen == null) {
			log.warn("No branch matched at step {} for audience {}; ending its journey", node.id(), a.getId());
			finish(a, AudienceState.SENT, "no branch matched at " + node.id() + " (" + why + ")");
			return;
		}

		String target = chosen.to();
		NodeDef targetNode = j.node(target);
		if (chosen.fallback() != null && chosen.fallback().cause() == FallbackCause.NOT_ON_WHATSAPP
				&& targetNode != null && targetNode.type() == NodeType.WHATSAPP && !citizen.isWhatsappCapable()) {
			target = chosen.fallback().to();
			why += " fallback=NOT_ON_WHATSAPP";
		}
		Instant notBefore = chosen.afterDays() == null ? null
				: cycleStart(a, now).plus(scaled(Duration.ofDays(chosen.afterDays())));
		CampaignRunLog.event(a.getId(), "DECISION", "node=" + node.id() + " " + why + " -> " + target
				+ (notBefore != null ? " notBefore=" + notBefore : ""));
		moveTo(a, j, target, notBefore, now, why);
	}

	static boolean isStatusDecision(NodeDef node) {
		return node.config().branches().stream().anyMatch(b -> b.when() != null && b.when().status() != null);
	}

	private Instant deadline(CampaignAudience a, NodeDef node, Instant now) {
		Instant entered = a.getNodeEnteredAt() != null ? a.getNodeEnteredAt() : now;
		Integer hours = node.config().waitHours();
		return entered.plus(scaled(Duration.ofHours(hours != null ? hours : 0)));
	}

	private MsgState messageState(CampaignAudience a, NodeDef node, Instant now, Instant deadline) {
		Optional<MessageLog> last = messageLogs.findFirstByAudienceIdAndCycleNoOrderByIdDesc(a.getId(), a.getCycleNo());
		if (last.isEmpty()) {
			return MsgState.FAILED;
		}
		boolean waitsForRead = node.config().branches().stream()
				.anyMatch(b -> b.when() != null && b.when().status() == StatusCode.READ_UNPAID);
		return switch (last.get().getStatus()) {
		case FAILED -> MsgState.FAILED;
		case READ -> MsgState.READ;
		case DELIVERED -> (waitsForRead && now.isBefore(deadline)) ? MsgState.PENDING : MsgState.DELIVERED;
		default -> now.isBefore(deadline) ? MsgState.PENDING : MsgState.EXPIRED;
		};
	}

	/** First branch whose status matches; otherwise the "otherwise" branch. PAID never matches here: paid people are stopped earlier. */
	static Branch firstStatusMatch(NodeDef node, MsgState state) {
		Branch otherwise = null;
		for (Branch b : node.config().branches()) {
			if (b.when() == null) {
				otherwise = b;
			} else if (b.when().status() != null && matches(b.when().status(), state)) {
				return b;
			}
		}
		return otherwise;
	}

	static boolean matches(StatusCode code, MsgState s) {
		return switch (code) {
		case PAID -> false;
		case DELIVERED_UNPAID -> s == MsgState.DELIVERED || s == MsgState.READ;
		case READ_UNPAID -> s == MsgState.READ;
		case NOT_DELIVERED_OR_NOT_READ -> s != MsgState.READ;
		case FAILED_OR_EXPIRED -> s == MsgState.FAILED || s == MsgState.EXPIRED;
		};
	}

	private Branch firstFieldMatch(CampaignAudience a, NodeDef node) {
		Branch otherwise = null;
		for (Branch b : node.config().branches()) {
			Condition w = b.when();
			if (w == null) {
				otherwise = b;
			} else if (w.field() != null && compare(fieldValue(a, w), w.op(), w.value())) {
				return b;
			}
		}
		return otherwise;
	}

	private long fieldValue(CampaignAudience a, Condition w) {
		return switch (w.field()) {
		case TOTAL_PENDING_PAISE -> audiences.pendingPaiseForAudience(a.getId());
		case CHALLAN_COUNT -> audiences.countPendingChallansForAudience(a.getId());
		};
	}

	static boolean compare(long actual, CondOp op, Long value) {
		if (op == null || value == null) {
			return false;
		}
		return switch (op) {
		case GTE -> actual >= value;
		case GT -> actual > value;
		case LTE -> actual <= value;
		case LT -> actual < value;
		case EQ -> actual == value;
		};
	}

	/** True when "payment sync freshness" is enforced and the last successful payment update is too old. */
	private boolean paymentSyncStale(Instant now) {
		int maxHours = props.journey().maxPaymentSyncAgeHours();
		if (maxHours <= 0) {
			return false;
		}
		Instant last = syncRuns.findFirstBySourceAndStatusOrderByStartedAtDesc(PAYMENT_SOURCE, SyncRunStatus.SUCCESS)
				.map(SyncRun::getFinishedAt).orElse(null);
		return last == null || last.isBefore(now.minus(Duration.ofHours(maxHours)));
	}

	// ---------- exit ----------

	private void exit(CampaignAudience a, JourneyDef j, NodeDef node, Instant now) {
		ExitKind kind = node.config().exitKind() != null ? node.config().exitKind() : ExitKind.STOP;
		switch (kind) {
		case PAID -> finish(a, AudienceState.PAID, "exit node " + node.id() + ": paid");
		case STOP -> finish(a, AudienceState.SENT, "exit node " + node.id() + ": journey complete");
		case NEXT_CYCLE -> {
			if (a.getCycleNo() >= j.maxCycles()) {
				finish(a, AudienceState.SENT, "max cycles (" + j.maxCycles() + ") reached");
				return;
			}
			Instant start = now.plus(scaled(Duration.ofDays(j.cycleGapDays())));
			CampaignOverviewLog.nextCycle(a.getCampaignId(), a.getCycleNo(), node.id(), j.start());
			a.setCycleNo(a.getCycleNo() + 1);
			a.setCycleStartedAt(start);
			a.setCurrentNodeId(j.start());
			a.setNodeEnteredAt(now);
			a.setCurrentStep(0);
			a.setNextActionAt(start);
			a.setState(AudienceState.PENDING);
			audiences.save(a);
			CampaignRunLog.event(a.getId(), "NEXT_CYCLE", "cycle=" + a.getCycleNo() + " startsAt=" + start);
		}
		}
	}

	// ---------- moving ----------

	/** Puts the person on the target step. It runs at notBefore (or now), later for waits and status checks. */
	private void moveTo(CampaignAudience a, JourneyDef j, String targetId, Instant notBefore, Instant now) {
		moveTo(a, j, targetId, notBefore, now, null);
	}

	private void moveTo(CampaignAudience a, JourneyDef j, String targetId, Instant notBefore, Instant now, String why) {
		NodeDef target = targetId == null ? null : j.node(targetId);
		if (target == null) {
			fail(a, "Journey step '" + targetId + "' not found");
			return;
		}
		Instant runAt = notBefore != null && notBefore.isAfter(now) ? notBefore : now;
		if (target.type() == NodeType.WAIT && target.config().waitHours() != null) {
			runAt = later(runAt, now.plus(scaled(Duration.ofHours(target.config().waitHours()))));
		}
		if (target.type() == NodeType.DECISION && isStatusDecision(target)) {
			runAt = later(runAt, now.plus(scaled(STATUS_POLL)));
		}
		String from = a.getCurrentNodeId();
		a.setCurrentNodeId(targetId);
		a.setNodeEnteredAt(now);
		a.setNextActionAt(runAt);
		a.setState(AudienceState.PENDING);
		a.setCurrentStep(Math.max(0, j.nodes().indexOf(target)));
		audiences.save(a);
		CampaignRunLog.event(a.getId(), "MOVE", from + " -> " + targetId + " (" + target.type() + ") runAt=" + runAt);
		CampaignOverviewLog.moved(a.getCampaignId(), a.getCycleNo(), from, targetId, why);
	}

	private Instant cycleStart(CampaignAudience a, Instant now) {
		return a.getCycleStartedAt() != null ? a.getCycleStartedAt() : now;
	}

	private static Instant later(Instant x, Instant y) {
		return x.isAfter(y) ? x : y;
	}

	private void defer(CampaignAudience a, Instant at) {
		a.setNextActionAt(at);
		audiences.save(a);
	}

	private void finish(CampaignAudience a, AudienceState state, String reason) {
		a.setState(state);
		a.setNextActionAt(null);
		audiences.save(a);
		CampaignRunLog.finished(a.getId(), state.name(), reason);
		CampaignOverviewLog.ended(a.getCampaignId(), a.getCycleNo(), a.getCurrentNodeId(), state.name());
	}

	private void fail(CampaignAudience a, String reason) {
		log.error("Audience {}: {}", a.getId(), reason);
		finish(a, AudienceState.FAILED, reason);
	}
}