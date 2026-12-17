package com.fortune4.challanrecovery.campaign.service;

import com.fortune4.challanrecovery.campaign.dto.RuleSetDtos.*;
import com.fortune4.challanrecovery.campaign.entity.AudienceRuleSet;
import com.fortune4.challanrecovery.campaign.repository.AudienceRuleSetRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

@Service
public class AudienceRuleSetService {

    private final AudienceRuleSetRepository repo;
    private final ObjectMapper mapper;

    public AudienceRuleSetService(AudienceRuleSetRepository repo, ObjectMapper mapper) {
        this.repo = repo;
        this.mapper = mapper;
    }

    @Transactional
    public Summary save(SaveRequest req, String user) {
        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 120)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required (max 120 characters)");
        if (req.rules() == null || !req.rules().isObject())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rules are required");
        if (repo.existsByNameIgnoreCaseAndArchivedFalse(name))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A rule set with this name already exists");

        AudienceRuleSet rs = new AudienceRuleSet();
        rs.setName(name);
        rs.setDescription(req.description());
        rs.setRules(mapper.writeValueAsString(req.rules()));
        rs.setCreatedBy(user);
        rs = repo.save(rs);
        return toSummary(rs);
    }
    
    @Transactional
    public Summary update(Long id, SaveRequest req) {
        AudienceRuleSet rs = repo.findByIdAndArchivedFalse(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule set not found"));

        String name = req.name() == null ? "" : req.name().trim();
        if (name.isEmpty() || name.length() > 120)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required (max 120 characters)");
        if (req.rules() == null || !req.rules().isObject())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rules are required");
        if (repo.existsByNameIgnoreCaseAndArchivedFalseAndIdNot(name, id))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A rule set with this name already exists");

        rs.setName(name);
        rs.setDescription(req.description());
        rs.setRules(mapper.writeValueAsString(req.rules()));
        rs.setUpdatedAt(Instant.now());
        return toSummary(rs);   // saved automatically at transaction end
    }

    @Transactional(readOnly = true)
    public List<Summary> list() {
        return repo.findByArchivedFalseOrderByUpdatedAtDesc().stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public Detail get(Long id) {
        AudienceRuleSet rs = repo.findByIdAndArchivedFalse(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule set not found"));
        return new Detail(rs.getId(), rs.getName(), rs.getDescription(), mapper.readTree(rs.getRules()));
    }

    @Transactional
    public void archive(Long id) {
        AudienceRuleSet rs = repo.findByIdAndArchivedFalse(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule set not found"));
        rs.setArchived(true);
        rs.setUpdatedAt(Instant.now());
    }

    private Summary toSummary(AudienceRuleSet r) {
        return new Summary(r.getId(), r.getName(), r.getDescription(), r.getUpdatedAt());
    }
}