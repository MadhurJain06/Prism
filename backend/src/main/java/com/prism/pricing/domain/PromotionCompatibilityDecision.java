package com.prism.pricing.domain;

import java.util.Objects;
import java.util.UUID;

/** Immutable compatibility rule scoped to one published rule set and application-overlap case. */
public record PromotionCompatibilityDecision(
        UUID ruleSetVersionId,
        UUID firstPromotionId,
        UUID secondPromotionId,
        OverlapCase overlapCase,
        Decision decision) {

    public enum OverlapCase { DISJOINT_LINES, OVERLAPPING_LINES, ORDER_WIDE }
    public enum Decision { COMPATIBLE, INCOMPATIBLE }

    public PromotionCompatibilityDecision {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(firstPromotionId, "firstPromotionId");
        Objects.requireNonNull(secondPromotionId, "secondPromotionId");
        Objects.requireNonNull(overlapCase, "overlapCase");
        Objects.requireNonNull(decision, "decision");
        if (firstPromotionId.compareTo(secondPromotionId) > 0) {
            UUID swap = firstPromotionId;
            firstPromotionId = secondPromotionId;
            secondPromotionId = swap;
        }
    }
}
