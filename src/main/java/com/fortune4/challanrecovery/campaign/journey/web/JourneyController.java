package com.fortune4.challanrecovery.campaign.journey.web;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import com.fortune4.challanrecovery.admin.web.AdminPanelController;
import com.fortune4.challanrecovery.campaign.entity.Campaign;
import com.fortune4.challanrecovery.campaign.enums.CampaignStatus;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.ValidationError;
import com.fortune4.challanrecovery.campaign.journey.service.DefaultJourney;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyService;
import com.fortune4.challanrecovery.campaign.repository.CampaignRepository;

/** Screen 2 "Plan the journey": the page plus the JSON endpoints it uses. */
@Controller
@AdminPanelController
@RequestMapping("/admin/campaigns/{id}/journey")
public class JourneyController {

	private final JourneyService journeys;
	private final CampaignRepository campaigns;

	public JourneyController(JourneyService journeys, CampaignRepository campaigns) {
		this.journeys = journeys;
		this.campaigns = campaigns;
	}

	@GetMapping
	public String page(@PathVariable Long id, Model model) {
		Campaign campaign = find(id);
		model.addAttribute("campaign", campaign);
		model.addAttribute("editable", campaign.getStatus() == CampaignStatus.DRAFT);
		return "admin/campaign-journey";
	}

	@GetMapping("/data")
	@ResponseBody
	public JourneyDef data(@PathVariable Long id) {
		return journeys.load(find(id));
	}

	@GetMapping("/default")
	@ResponseBody
	public JourneyDef defaults(@PathVariable Long id) {
		find(id);
		return DefaultJourney.build();
	}

	@PutMapping
	@ResponseBody
	public ResponseEntity<Object> save(@PathVariable Long id, @RequestBody JourneyDef def) {
		find(id);
		try {
			List<ValidationError> errors = journeys.save(id, def);
			if (!errors.isEmpty()) {
				return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of("errors", errors));
			}
			return ResponseEntity.ok(Map.of("saved", true));
		} catch (IllegalStateException e) {
			return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", e.getMessage()));
		}
	}

	private Campaign find(Long id) {
		return campaigns.findById(id)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Campaign not found"));
	}
}
