package com.prism.persistence.rule;

import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompositionDecision;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Complete immutable input for one atomic rule-set publication. */
public record RuleSetPublication(
        UUID ruleSetVersionId,
        UUID expectedBaseVersionId,
        String evaluatorVersion,
        List<RuleSetPromotion> promotions,
        List<PromotionCompatibilityDecision> compatibilityDecisions,
        List<PromotionCompositionDecision> compositionDecisions) {
    public RuleSetPublication {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(evaluatorVersion, "evaluatorVersion");
        if (evaluatorVersion.isBlank()) throw new IllegalArgumentException("evaluatorVersion must not be blank");
        promotions = List.copyOf(Objects.requireNonNull(promotions, "promotions"));
        compatibilityDecisions = List.copyOf(Objects.requireNonNull(compatibilityDecisions, "compatibilityDecisions"));
        compositionDecisions = List.copyOf(Objects.requireNonNull(compositionDecisions, "compositionDecisions"));
    }
}
