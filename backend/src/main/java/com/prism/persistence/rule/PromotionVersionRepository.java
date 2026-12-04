package com.prism.persistence.rule;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromotionVersionRepository extends JpaRepository<PromotionVersionEntity, UUID> {
    @EntityGraph(attributePaths = "promotion")
    List<PromotionVersionEntity> findByRuleSetVersionId(UUID ruleSetVersionId);
}
