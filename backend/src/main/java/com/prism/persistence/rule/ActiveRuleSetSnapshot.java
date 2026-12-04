package com.prism.persistence.rule;

import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompositionDecision;
import java.util.List;
import java.util.UUID;

public record ActiveRuleSetSnapshot(UUID id, long sequence, String evaluatorVersion,
                                    List<Promotion> promotions,
                                    List<PromotionCompatibilityDecision> compatibility,
                                    List<PromotionCompositionDecision> composition) {
    public ActiveRuleSetSnapshot {
        promotions = List.copyOf(promotions);
        compatibility = List.copyOf(compatibility);
        composition = List.copyOf(composition);
    }
}
