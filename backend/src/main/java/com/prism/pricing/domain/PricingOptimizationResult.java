package com.prism.pricing.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Outcome of exact pricing search; error outcomes never carry an incumbent. */
public record PricingOptimizationResult(
        Outcome outcome,
        Optional<PromotionCombinationResult> selectedCombination,
        long visitedStates,
        List<PromotionCombinationResult.RejectedPair> rejectedPairs,
        List<RejectedCandidate> rejectedCandidates) {

    public enum Outcome { SUCCESS, PRICING_SEARCH_BUDGET_EXCEEDED, UNRESOLVED_PRIORITY }
    public enum RejectionReason { NOT_SELECTED_FROM_OPTIMAL_COMBINATION }

    public record RejectedCandidate(UUID promotionId, RejectionReason reason) {
        public RejectedCandidate {
            Objects.requireNonNull(promotionId, "promotionId");
            Objects.requireNonNull(reason, "reason");
        }
    }

    public PricingOptimizationResult {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(selectedCombination, "selectedCombination");
        if (visitedStates < 0) throw new IllegalArgumentException("visitedStates must be nonnegative");
        if ((outcome == Outcome.SUCCESS) != selectedCombination.isPresent()) {
            throw new IllegalArgumentException("only successful results may contain a selected combination");
        }
        selectedCombination.ifPresent(result -> {
            if (result.status() != PromotionCombinationResult.Status.ACCEPTED) {
                throw new IllegalArgumentException("selected combination must be accepted");
            }
        });
        Objects.requireNonNull(rejectedPairs, "rejectedPairs");
        ArrayList<PromotionCombinationResult.RejectedPair> pairs = new ArrayList<>(rejectedPairs);
        pairs.sort(Comparator.comparing(PromotionCombinationResult.RejectedPair::firstPromotionId)
                .thenComparing(PromotionCombinationResult.RejectedPair::secondPromotionId)
                .thenComparing(PromotionCombinationResult.RejectedPair::reason));
        rejectedPairs = List.copyOf(pairs);
        Objects.requireNonNull(rejectedCandidates, "rejectedCandidates");
        ArrayList<RejectedCandidate> candidates = new ArrayList<>(rejectedCandidates);
        candidates.sort(Comparator.comparing(RejectedCandidate::promotionId)
                .thenComparing(RejectedCandidate::reason));
        rejectedCandidates = List.copyOf(candidates);
    }
}
