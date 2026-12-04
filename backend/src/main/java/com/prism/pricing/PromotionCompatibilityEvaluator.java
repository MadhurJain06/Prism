package com.prism.pricing;

import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompatibilityResult;
import com.prism.pricing.domain.PromotionType;
import java.util.Collection;
import java.util.Objects;
import java.util.UUID;

/** Resolves one pair using exclusivity and an exact versioned compatibility decision. */
public final class PromotionCompatibilityEvaluator {

    public PromotionCompatibilityResult evaluate(
            UUID ruleSetVersionId,
            Promotion first,
            PromotionApplication firstApplication,
            Promotion second,
            PromotionApplication secondApplication,
            Collection<PromotionCompatibilityDecision> decisions) {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(firstApplication, "firstApplication");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(secondApplication, "secondApplication");
        Objects.requireNonNull(decisions, "decisions");
        if (!first.id().equals(firstApplication.promotionId())
                || !second.id().equals(secondApplication.promotionId())) {
            throw new IllegalArgumentException("each application must belong to its promotion");
        }

        var overlapCase = classify(first, firstApplication, second, secondApplication);
        if (first.exclusivityGroup().isPresent()
                && first.exclusivityGroup().equals(second.exclusivityGroup())) {
            return result(ruleSetVersionId, first, second, overlapCase,
                    PromotionCompatibilityResult.Status.INCOMPATIBLE,
                    PromotionCompatibilityResult.Reason.SAME_EXCLUSIVITY_GROUP);
        }

        UUID firstId = first.id().compareTo(second.id()) <= 0 ? first.id() : second.id();
        UUID secondId = first.id().compareTo(second.id()) <= 0 ? second.id() : first.id();
        PromotionCompatibilityDecision match = null;
        for (PromotionCompatibilityDecision decision : decisions) {
            Objects.requireNonNull(decision, "decision");
            if (decision.ruleSetVersionId().equals(ruleSetVersionId)
                    && decision.firstPromotionId().equals(firstId)
                    && decision.secondPromotionId().equals(secondId)
                    && decision.overlapCase() == overlapCase) {
                if (match != null) {
                    throw new IllegalArgumentException("duplicate compatibility decisions for the same pair and case");
                }
                match = decision;
            }
        }
        if (match == null) {
            return result(ruleSetVersionId, first, second, overlapCase,
                    PromotionCompatibilityResult.Status.UNRESOLVED,
                    PromotionCompatibilityResult.Reason.MISSING_DECISION);
        }
        boolean compatible = match.decision() == PromotionCompatibilityDecision.Decision.COMPATIBLE;
        return result(ruleSetVersionId, first, second, overlapCase,
                compatible ? PromotionCompatibilityResult.Status.COMPATIBLE
                        : PromotionCompatibilityResult.Status.INCOMPATIBLE,
                compatible ? PromotionCompatibilityResult.Reason.EXPLICIT_COMPATIBLE
                        : PromotionCompatibilityResult.Reason.EXPLICIT_INCOMPATIBLE);
    }

    private static PromotionCompatibilityDecision.OverlapCase classify(
            Promotion first, PromotionApplication firstApplication,
            Promotion second, PromotionApplication secondApplication) {
        if (hasOrderWideEffect(first, firstApplication) || hasOrderWideEffect(second, secondApplication)) {
            return PromotionCompatibilityDecision.OverlapCase.ORDER_WIDE;
        }
        boolean overlaps = firstApplication.affectedLineIds().stream()
                .anyMatch(secondApplication.affectedLineIds()::contains);
        return overlaps ? PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES
                : PromotionCompatibilityDecision.OverlapCase.DISJOINT_LINES;
    }

    private static boolean hasOrderWideEffect(Promotion promotion, PromotionApplication application) {
        return application.orderLevelDiscountMinor() > 0
                || promotion.type() == PromotionType.ORDER_LEVEL_THRESHOLD
                || promotion.type() == PromotionType.NTH_VISIT_IN_MONTH;
    }

    private static PromotionCompatibilityResult result(
            UUID ruleSetVersionId, Promotion first, Promotion second,
            PromotionCompatibilityDecision.OverlapCase overlapCase,
            PromotionCompatibilityResult.Status status, PromotionCompatibilityResult.Reason reason) {
        return new PromotionCompatibilityResult(ruleSetVersionId, first.id(), second.id(), overlapCase, status, reason);
    }
}
