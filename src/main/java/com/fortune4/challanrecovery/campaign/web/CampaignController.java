package com.fortune4.challanrecovery.campaign.web;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.UUID;

import com.fortune4.challanrecovery.admin.web.AdminPanelController;
import com.fortune4.challanrecovery.campaign.config.CampaignRabbitConfig;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewRequest;
import com.fortune4.challanrecovery.campaign.dto.AudiencePreviewResponse;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.service.CampaignAudienceService;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendRequest;
import com.fortune4.challanrecovery.campaign.service.MessageChannelSender.SendResult;
import com.fortune4.challanrecovery.channel.whatsapp.service.WhatsAppSender;

@Controller
@AdminPanelController
@RequestMapping("/admin/campaigns")
public class CampaignController {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	public record SaveDraftRequest(Long id, String name, String startAt, Long audienceRuleSetId, AudiencePreviewRequest audience) {
	}

	public record SaveDraftResponse(Long id, String name, String status) {
	}

	public record FilterMetaResponse(List<String> divisions, List<String> offences, List<String> languages,
			List<String> sources, String latestSyncLabel) {
	}

	public record TestWhatsAppRequest(String mobile, String language, String templateName,
			List<String> parameters) {
	}

	private final CampaignAudienceService audienceService;
	private final WhatsAppSender whatsAppSender;
	private final RabbitTemplate rabbitTemplate;

	public CampaignController(CampaignAudienceService audienceService, WhatsAppSender whatsAppSender,
			RabbitTemplate rabbitTemplate) {
		this.audienceService = audienceService;
		this.whatsAppSender = whatsAppSender;
		this.rabbitTemplate = rabbitTemplate;
	}

	private static final DateTimeFormatter SYNC_LABEL_FMT = DateTimeFormatter.ofPattern("dd MMM, HH:mm").withZone(IST);

	@GetMapping("/new")
	public String newCampaign(@RequestParam(required = false) Long draftId, Model model) {
		model.addAttribute("defaultStart", LocalDateTime.now(IST).plusHours(1).withMinute(0).withSecond(0).withNano(0));
		if (draftId != null) {
			audienceService.findDraft(draftId).ifPresent(c -> {
				model.addAttribute("draftId", c.getId());
				model.addAttribute("draftName", c.getName());
				model.addAttribute("draftStartAt",
						c.getStartAt() != null ? LocalDateTime.ofInstant(c.getStartAt(), IST) : null);
				model.addAttribute("draftRuleSetId", c.getAudienceRuleSetId());
				model.addAttribute("draftFilterJson", audienceService.toFilterJson(c));
			});
		}
		return "admin/campaign-audience";
	}

	@GetMapping("/meta")
	@ResponseBody
	public FilterMetaResponse filterMeta() {
		Instant latest = audienceService.getLatestSyncTime();
		String label = latest != null ? "Latest sync · " + SYNC_LABEL_FMT.format(latest) : "Latest sync";
		return new FilterMetaResponse(
				audienceService.getAvailableDivisions(),
				audienceService.getAvailableOffences(),
				audienceService.getAvailableLanguages(),
				audienceService.getAvailableSources(),
				label);
	}

	@PostMapping({ "/preview", "/audience-preview" })
	@ResponseBody
	public AudiencePreviewResponse previewAudience(@RequestBody AudiencePreviewRequest request) {
		return audienceService.previewAudience(request);
	}

	@PostMapping("/draft")
	@ResponseBody
	public SaveDraftResponse saveDraft(@RequestBody SaveDraftRequest request) {
		Instant startAt = null;
		if (request.startAt() != null && !request.startAt().isBlank()) {
			startAt = LocalDateTime.parse(request.startAt()).atZone(IST).toInstant();
		}
		Campaign saved = audienceService.saveDraft(request.id(), request.name(), startAt, request.audienceRuleSetId(), request.audience());
		return new SaveDraftResponse(saved.getId(), saved.getName(), saved.getStatus().name());
	}

	@PostMapping("/{id}/launch")
	@ResponseBody
	public SaveDraftResponse launch(@PathVariable Long id) {
		Campaign preparing = audienceService.markPreparing(id);
		try {
			rabbitTemplate.convertAndSend(CampaignRabbitConfig.LAUNCH_QUEUE, String.valueOf(id));
		} catch (Exception e) {
			audienceService.revertPreparingToDraft(id);
			throw e;
		}
		return new SaveDraftResponse(preparing.getId(), preparing.getName(), preparing.getStatus().name());
	}

	@PostMapping("/test-whatsapp")
	@ResponseBody
	public SendResult testWhatsApp(@RequestBody TestWhatsAppRequest request) {
		String clientRef = "TEST-" + UUID.randomUUID();
		return whatsAppSender.send(new SendRequest(clientRef, request.mobile(), request.language(),
				request.templateName(), request.parameters()));
	}
}
