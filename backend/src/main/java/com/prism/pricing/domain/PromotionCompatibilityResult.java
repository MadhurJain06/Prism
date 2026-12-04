package com.prism.pricing.domain;

import java.util.Objects;
import java.util.UUID;

/** Deterministic outcome and reason for one promotion-application pair. */
public record PromotionCompatibilityResult(
        UUID ruleSetVersionId,
        UUID firstPromotionId,
        UUID secondPromotionId,
        PromotionCompatibilityDecision.OverlapCase overlapCase,
        Status status,
        Reason reason) {

    public enum Status { COMPATIBLE, INCOMPATIBLE, UNRESOLVED }
    public enum Reason { SAME_EXCLUSIVITY_GROUP, EXPLICIT_COMPATIBLE, EXPLICIT_INCOMPATIBLE, MISSING_DECISION }

    public PromotionCompatibilityResult {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(firstPromotionId, "firstPromotionId");
        Objects.requireNonNull(secondPromotionId, "secondPromotionId");
        Objects.requireNonNull(overlapCase, "overlapCase");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(reason, "reason");
        if (firstPromotionId.compareTo(secondPromotionId) > 0) {
            UUID swap = firstPromotionId;
            firstPromotionId = secondPromotionId;
            secondPromotionId = swap;
        }
        if ((status == Status.COMPATIBLE) != (reason == Reason.EXPLICIT_COMPATIBLE)
                && !(status == Status.INCOMPATIBLE && reason == Reason.SAME_EXCLUSIVITY_GROUP)
                && !(status == Status.INCOMPATIBLE && reason == Reason.EXPLICIT_INCOMPATIBLE)
                && !(status == Status.UNRESOLVED && reason == Reason.MISSING_DECISION)) {
            throw new IllegalArgumentException("status and reason are inconsistent");
        }
    }
}
