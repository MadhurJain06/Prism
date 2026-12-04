package com.prism.persistence.rule;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionCompatibilityRepository extends JpaRepository<PromotionCompatibilityEntity, UUID> {
    @EntityGraph(attributePaths = "ruleSetVersion")
    List<PromotionCompatibilityEntity> findByRuleSetVersionId(UUID ruleSetVersionId);
}
