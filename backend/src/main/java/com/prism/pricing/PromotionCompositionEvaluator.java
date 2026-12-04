package com.prism.pricing;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionCombinationResult;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompatibilityResult;
import com.prism.pricing.domain.PromotionCompositionDecision;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** Combines independently calculated applications only when both pairwise permissions exist. */
public final class PromotionCompositionEvaluator {

    public PromotionCombinationResult compose(
            UUID ruleSetVersionId,
            Cart cart,
            List<PromotionApplication> applications,
            Collection<PromotionCompatibilityResult> compatibilityResults,
            Collection<PromotionCompositionDecision> compositionDecisions) {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(applications, "applications");
        Objects.requireNonNull(compatibilityResults, "compatibilityResults");
        Objects.requireNonNull(compositionDecisions, "compositionDecisions");

        List<PromotionApplication> ordered = applications.stream()
                .map(application -> Objects.requireNonNull(application, "application"))
                .sorted(Comparator.comparing(PromotionApplication::promotionId)).toList();
        if (new HashSet<>(ordered.stream().map(PromotionApplication::promotionId).toList()).size() != ordered.size()) {
            throw new IllegalArgumentException("promotion applications must have unique promotion IDs");
        }
        Map<String, CartItem> cartLines = new HashMap<>();
        for (CartItem item : cart.items()) cartLines.put(item.lineId(), item);
        for (PromotionApplication application : ordered) {
            if (!cartLines.keySet().containsAll(application.lineDiscountAllocationsMinor().keySet())) {
                throw new IllegalArgumentException("application references a line that is not in the cart");
            }
        }

        List<PromotionCombinationResult.RejectedPair> rejected = validatePairs(
                ruleSetVersionId, ordered, compatibilityResults, compositionDecisions);
        long originalTotal = cart.originalTotalMinor();
        if (!rejected.isEmpty()) {
            return new PromotionCombinationResult(originalTotal, 0, originalTotal, Map.of(), 0,
                    List.of(), rejected, PromotionCombinationResult.Status.REJECTED);
        }

        Map<String, Long> requestedByLine = new TreeMap<>();
        long requestedOrderLevel = 0;
        for (PromotionApplication application : ordered) {
            for (Map.Entry<String, Long> allocation : application.lineDiscountAllocationsMinor().entrySet()) {
                requestedByLine.merge(allocation.getKey(), allocation.getValue(), Math::addExact);
            }
            requestedOrderLevel = Math.addExact(requestedOrderLevel, application.orderLevelDiscountMinor());
        }

        Map<String, Long> lineDiscounts = new TreeMap<>();
        long lineDiscountTotal = 0;
        for (Map.Entry<String, Long> requested : requestedByLine.entrySet()) {
            long lineValue = cartLines.get(requested.getKey()).lineTotalMinor();
            long applied = Math.min(lineValue, requested.getValue());
            lineDiscounts.put(requested.getKey(), applied);
            lineDiscountTotal = Math.addExact(lineDiscountTotal, applied);
        }
        long remainingCartValue = Math.subtractExact(originalTotal, lineDiscountTotal);
        long orderDiscount = Math.min(remainingCartValue, requestedOrderLevel);
        long totalDiscount = Math.addExact(lineDiscountTotal, orderDiscount);
        long finalTotal = Math.subtractExact(originalTotal, totalDiscount);
        return new PromotionCombinationResult(originalTotal, totalDiscount, finalTotal,
                lineDiscounts, orderDiscount, ordered, List.of(), PromotionCombinationResult.Status.ACCEPTED);
    }

    private static List<PromotionCombinationResult.RejectedPair> validatePairs(
            UUID ruleSetVersionId,
            List<PromotionApplication> applications,
            Collection<PromotionCompatibilityResult> compatibilityResults,
            Collection<PromotionCompositionDecision> compositionDecisions) {
        ArrayList<PromotionCombinationResult.RejectedPair> rejected = new ArrayList<>();
        for (int i = 0; i < applications.size(); i++) {
            for (int j = i + 1; j < applications.size(); j++) {
                UUID firstId = applications.get(i).promotionId();
                UUID secondId = applications.get(j).promotionId();
                PromotionCompatibilityResult compatibility = uniqueCompatibility(
                        ruleSetVersionId, firstId, secondId, compatibilityResults);
                if (compatibility == null) {
                    rejected.add(rejection(firstId, secondId,
                            PromotionCombinationResult.RejectionReason.MISSING_COMPATIBILITY_RESULT));
                    continue;
                }
                if (compatibility.status() != PromotionCompatibilityResult.Status.COMPATIBLE) {
                    rejected.add(rejection(firstId, secondId,
                            compatibility.status() == PromotionCompatibilityResult.Status.UNRESOLVED
                                    ? PromotionCombinationResult.RejectionReason.UNRESOLVED_COMPATIBILITY
                                    : PromotionCombinationResult.RejectionReason.INCOMPATIBLE));
                    continue;
                }
                PromotionCompositionDecision decision = uniqueComposition(
                        ruleSetVersionId, firstId, secondId, compatibility.overlapCase(), compositionDecisions);
                if (decision == null) {
                    rejected.add(rejection(firstId, secondId,
                            PromotionCombinationResult.RejectionReason.MISSING_COMPOSITION_DECISION));
                }
            }
        }
        return List.copyOf(rejected);
    }

    private static PromotionCompatibilityResult uniqueCompatibility(
            UUID version, UUID first, UUID second, Collection<PromotionCompatibilityResult> results) {
        PromotionCompatibilityResult found = null;
        for (PromotionCompatibilityResult result : results) {
            Objects.requireNonNull(result, "compatibilityResult");
            if (result.ruleSetVersionId().equals(version)
                    && result.firstPromotionId().equals(first)
                    && result.secondPromotionId().equals(second)) {
                if (found != null) throw new IllegalArgumentException("duplicate compatibility results for a pair");
                found = result;
            }
        }
        return found;
    }

    private static PromotionCompositionDecision uniqueComposition(
            UUID version, UUID first, UUID second, PromotionCompatibilityDecision.OverlapCase overlapCase,
            Collection<PromotionCompositionDecision> decisions) {
        PromotionCompositionDecision found = null;
        for (PromotionCompositionDecision decision : decisions) {
            Objects.requireNonNull(decision, "compositionDecision");
            if (decision.ruleSetVersionId().equals(version)
                    && decision.firstPromotionId().equals(first)
                    && decision.secondPromotionId().equals(second)
                    && decision.overlapCase() == overlapCase) {
                if (found != null) throw new IllegalArgumentException("duplicate composition decisions for a pair");
                found = decision;
            }
        }
        return found;
    }

    private static PromotionCombinationResult.RejectedPair rejection(
            UUID first, UUID second, PromotionCombinationResult.RejectionReason reason) {
        return new PromotionCombinationResult.RejectedPair(first, second, reason);
    }
}
