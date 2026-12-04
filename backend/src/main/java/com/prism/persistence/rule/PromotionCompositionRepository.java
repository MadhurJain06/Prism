package com.prism.persistence.rule;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionCompositionRepository extends JpaRepository<PromotionCompositionEntity, UUID> {
    @EntityGraph(attributePaths = "ruleSetVersion")
    List<PromotionCompositionEntity> findByRuleSetVersionId(UUID ruleSetVersionId);
}
