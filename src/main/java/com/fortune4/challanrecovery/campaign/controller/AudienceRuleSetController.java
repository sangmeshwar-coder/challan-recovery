package com.fortune4.challanrecovery.campaign.controller;

import com.fortune4.challanrecovery.admin.web.AdminPanelController;
import com.fortune4.challanrecovery.campaign.dto.RuleSetDtos.*;
import com.fortune4.challanrecovery.campaign.service.AudienceRuleSetService;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@AdminPanelController
@RequestMapping("/admin/campaigns/rule-sets")
public class AudienceRuleSetController {

    private final AudienceRuleSetService service;

    public AudienceRuleSetController(AudienceRuleSetService service) {
        this.service = service;
    }

    @GetMapping
    public List<Summary> list() { return service.list(); }

    @GetMapping("/{id}")
    public Detail get(@PathVariable Long id) { return service.get(id); }

    @PostMapping
    public Summary save(@RequestBody SaveRequest req, Principal principal) {
        return service.save(req, principal.getName());
    }

    @DeleteMapping("/{id}")
    public void archive(@PathVariable Long id) { service.archive(id); }
    
    @PutMapping("/{id}")
    public Summary update(@PathVariable Long id, @RequestBody SaveRequest req) {
        return service.update(id, req);
    }
}