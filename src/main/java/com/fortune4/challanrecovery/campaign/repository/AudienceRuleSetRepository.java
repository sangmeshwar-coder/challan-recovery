package com.fortune4.challanrecovery.campaign.repository;

import com.fortune4.challanrecovery.campaign.entity.AudienceRuleSet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AudienceRuleSetRepository extends JpaRepository<AudienceRuleSet, Long> {
    List<AudienceRuleSet> findByArchivedFalseOrderByUpdatedAtDesc();
    Optional<AudienceRuleSet> findByIdAndArchivedFalse(Long id);
    boolean existsByNameIgnoreCaseAndArchivedFalse(String name);
    boolean existsByNameIgnoreCaseAndArchivedFalseAndIdNot(String name, Long id);
}
