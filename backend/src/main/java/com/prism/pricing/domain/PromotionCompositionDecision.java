package com.prism.pricing.domain;

import java.util.Objects;
import java.util.UUID;

/** Published, immutable permission to compose one specific promotion pair. */
public record PromotionCompositionDecision(
        UUID ruleSetVersionId,
        UUID firstPromotionId,
        UUID secondPromotionId,
        PromotionCompatibilityDecision.OverlapCase overlapCase,
        Policy policy) {

    public enum Policy { ADDITIVE_CAPPED }

    public PromotionCompositionDecision {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(firstPromotionId, "firstPromotionId");
        Objects.requireNonNull(secondPromotionId, "secondPromotionId");
        Objects.requireNonNull(overlapCase, "overlapCase");
        Objects.requireNonNull(policy, "policy");
        if (firstPromotionId.compareTo(secondPromotionId) > 0) {
            UUID swap = firstPromotionId;
            firstPromotionId = secondPromotionId;
            secondPromotionId = swap;
        }
    }
}
