package com.prism.pricing;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.PriorityDirection;
import com.prism.pricing.domain.PricingCandidate;
import com.prism.pricing.domain.PricingOptimizationResult;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Exact include/exclude branch-and-bound search over eligible single-promotion applications. */
public final class PricingOptimizer {

    private final PromotionCompatibilityEvaluator compatibilityEvaluator;
    private final PromotionCompositionEvaluator compositionEvaluator;

    public PricingOptimizer() {
        this(new PromotionCompatibilityEvaluator(), new PromotionCompositionEvaluator());
    }

    PricingOptimizer(PromotionCompatibilityEvaluator compatibilityEvaluator,
                     PromotionCompositionEvaluator compositionEvaluator) {
        this.compatibilityEvaluator = Objects.requireNonNull(compatibilityEvaluator, "compatibilityEvaluator");
        this.compositionEvaluator = Objects.requireNonNull(compositionEvaluator, "compositionEvaluator");
    }

    public PricingOptimizationResult optimize(
            UUID ruleSetVersionId,
            Cart cart,
            List<PricingCandidate> candidates,
            Collection<PromotionCompatibilityDecision> compatibilityDecisions,
            Collection<PromotionCompositionDecision> compositionDecisions,
            Optional<PriorityDirection> priorityDirection,
            long stateBudget) {
        Objects.requireNonNull(ruleSetVersionId, "ruleSetVersionId");
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(compatibilityDecisions, "compatibilityDecisions");
        Objects.requireNonNull(compositionDecisions, "compositionDecisions");
        Objects.requireNonNull(priorityDirection, "priorityDirection");
        if (stateBudget <= 0) throw new IllegalArgumentException("stateBudget must be positive");

        List<PricingCandidate> ordered = candidates.stream()
                .map(candidate -> Objects.requireNonNull(candidate, "candidate"))
                .sorted(Comparator.comparingLong((PricingCandidate c) -> c.application().totalDiscountMinor())
                        .reversed().thenComparing(c -> c.promotion().id()))
                .toList();
        Set<UUID> ids = new HashSet<>();
        for (PricingCandidate candidate : ordered) {
            if (!ids.add(candidate.promotion().id())) {
                throw new IllegalArgumentException("candidate promotion IDs must be unique");
            }
        }

        Map<PairKey, List<PromotionCompatibilityDecision>> compatibilityByPair = new HashMap<>();
        for (PromotionCompatibilityDecision decision : compatibilityDecisions) {
            Objects.requireNonNull(decision, "compatibilityDecision");
            if (decision.ruleSetVersionId().equals(ruleSetVersionId)) {
                compatibilityByPair.computeIfAbsent(
                        new PairKey(decision.firstPromotionId(), decision.secondPromotionId()), ignored -> new ArrayList<>())
                        .add(decision);
            }
        }
        Map<PairKey, List<PromotionCompositionDecision>> compositionByPair = new HashMap<>();
        for (PromotionCompositionDecision decision : compositionDecisions) {
            Objects.requireNonNull(decision, "compositionDecision");
            if (decision.ruleSetVersionId().equals(ruleSetVersionId)) {
                compositionByPair.computeIfAbsent(
                        new PairKey(decision.firstPromotionId(), decision.secondPromotionId()), ignored -> new ArrayList<>())
                        .add(decision);
            }
        }
        compatibilityByPair.replaceAll((ignored, values) -> List.copyOf(values));
        compositionByPair.replaceAll((ignored, values) -> List.copyOf(values));

        Map<PairKey, PairData> pairs = new HashMap<>();
        List<PromotionCombinationResult.RejectedPair> rejectedPairs = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            for (int j = i + 1; j < ordered.size(); j++) {
                PricingCandidate first = ordered.get(i);
                PricingCandidate second = ordered.get(j);
                PairKey key = new PairKey(first.promotion().id(), second.promotion().id());
                List<PromotionCompatibilityDecision> pairCompatibility =
                        compatibilityByPair.getOrDefault(key, List.of());
                PromotionCompatibilityResult compatibility = compatibilityEvaluator.evaluate(
                        ruleSetVersionId, first.promotion(), first.application(),
                        second.promotion(), second.application(), pairCompatibility);
                List<PromotionCompositionDecision> pairComposition = compositionByPair.getOrDefault(key, List.of());
                PromotionCombinationResult pairCheck = compositionEvaluator.compose(
                        ruleSetVersionId, cart, List.of(first.application(), second.application()),
                        List.of(compatibility), pairComposition);
                rejectedPairs.addAll(pairCheck.rejectedPairs());
                pairs.put(key, new PairData(compatibility, pairComposition));
            }
        }

        Search search = new Search(ruleSetVersionId, cart, ordered, pairs, priorityDirection, stateBudget);
        try {
            search.visit(0, new ArrayList<>());
        } catch (SearchBudgetExceeded ignored) {
            return new PricingOptimizationResult(PricingOptimizationResult.Outcome.PRICING_SEARCH_BUDGET_EXCEEDED,
                    Optional.empty(), search.visitedStates, rejectedPairs, List.of());
        }
        if (search.best == null) throw new IllegalStateException("empty combination must be a valid search result");
        if (search.priorityAmbiguous) {
            return new PricingOptimizationResult(PricingOptimizationResult.Outcome.UNRESOLVED_PRIORITY,
                    Optional.empty(), search.visitedStates, rejectedPairs, List.of());
        }

        Set<UUID> selectedIds = new HashSet<>(search.best.selectedPromotionApplications().stream()
                .map(PromotionApplication::promotionId).toList());
        List<PricingOptimizationResult.RejectedCandidate> rejectedCandidates = ordered.stream()
                .map(candidate -> candidate.promotion().id())
                .filter(id -> !selectedIds.contains(id))
                .map(id -> new PricingOptimizationResult.RejectedCandidate(id,
                        PricingOptimizationResult.RejectionReason.NOT_SELECTED_FROM_OPTIMAL_COMBINATION))
                .toList();
        return new PricingOptimizationResult(PricingOptimizationResult.Outcome.SUCCESS,
                Optional.of(search.best), search.visitedStates, rejectedPairs, rejectedCandidates);
    }

    private final class Search {
        private final UUID version;
        private final Cart cart;
        private final List<PricingCandidate> candidates;
        private final Map<PairKey, PairData> pairs;
        private final Optional<PriorityDirection> direction;
        private final long budget;
        private long visitedStates;
        private PromotionCombinationResult best;
        private List<Integer> bestPriorityVector;
        private boolean priorityAmbiguous;

        private Search(UUID version, Cart cart, List<PricingCandidate> candidates,
                       Map<PairKey, PairData> pairs, Optional<PriorityDirection> direction, long budget) {
            this.version = version;
            this.cart = cart;
            this.candidates = candidates;
            this.pairs = pairs;
            this.direction = direction;
            this.budget = budget;
        }

        private void visit(int nextIndex, List<PricingCandidate> selected) {
            if (visitedStates >= budget) throw new SearchBudgetExceeded();
            visitedStates++;

            PromotionCombinationResult current = compose(selected);
            if (current.status() == PromotionCombinationResult.Status.REJECTED) return;
            consider(current);
            if (nextIndex == candidates.size()) return;

            long lowerBound = lowerBound(current.finalTotalMinor(), nextIndex);
            if (best != null && lowerBound > best.finalTotalMinor()) return;

            selected.add(candidates.get(nextIndex));
            visit(nextIndex + 1, selected);
            selected.remove(selected.size() - 1);
            visit(nextIndex + 1, selected);
        }

        private PromotionCombinationResult compose(List<PricingCandidate> selected) {
            List<PromotionApplication> applications = selected.stream().map(PricingCandidate::application).toList();
            List<PromotionCompatibilityResult> compatibility = new ArrayList<>();
            List<PromotionCompositionDecision> composition = new ArrayList<>();
            for (int i = 0; i < selected.size(); i++) {
                for (int j = i + 1; j < selected.size(); j++) {
                    PairData pair = pairs.get(new PairKey(
                            selected.get(i).promotion().id(), selected.get(j).promotion().id()));
                    if (pair == null) throw new IllegalStateException("candidate pair was not precomputed");
                    compatibility.add(pair.compatibility());
                    composition.addAll(pair.compositionDecisions());
                }
            }
            return compositionEvaluator.compose(version, cart, applications, compatibility, composition);
        }

        private void consider(PromotionCombinationResult candidate) {
            int count = candidate.selectedPromotionApplications().size();
            if (best == null || candidate.finalTotalMinor() < best.finalTotalMinor()
                    || (candidate.finalTotalMinor() == best.finalTotalMinor()
                    && count < best.selectedPromotionApplications().size())) {
                best = candidate;
                bestPriorityVector = priorityVector(candidate);
                priorityAmbiguous = false;
                return;
            }
            if (candidate.finalTotalMinor() != best.finalTotalMinor()
                    || count != best.selectedPromotionApplications().size()) return;

            List<Integer> candidatePriorities = priorityVector(candidate);
            if (direction.isEmpty()) {
                if (!candidatePriorities.equals(bestPriorityVector)) {
                    priorityAmbiguous = true;
                } else if (compareIds(candidate, best) < 0) {
                    best = candidate;
                }
            } else if (compareTieBreak(candidate, best, candidatePriorities, bestPriorityVector,
                    direction.orElseThrow()) < 0) {
                best = candidate;
                bestPriorityVector = candidatePriorities;
            }
        }

        private List<Integer> priorityVector(PromotionCombinationResult result) {
            Set<UUID> selectedIds = new HashSet<>(result.selectedPromotionApplications().stream()
                    .map(PromotionApplication::promotionId).toList());
            return candidates.stream().filter(candidate -> selectedIds.contains(candidate.promotion().id()))
                    .map(candidate -> candidate.promotion().priority()).sorted().toList();
        }

        private long lowerBound(long currentTotal, int firstRemaining) {
            long remainingUpperBound = 0;
            for (int i = firstRemaining; i < candidates.size(); i++) {
                long discount = candidates.get(i).application().totalDiscountMinor();
                long room = currentTotal - remainingUpperBound;
                if (discount >= room) return 0;
                remainingUpperBound = Math.addExact(remainingUpperBound, discount);
            }
            return currentTotal - remainingUpperBound;
        }
    }

    private static int compareTieBreak(PromotionCombinationResult first, PromotionCombinationResult second,
                                       List<Integer> firstPriorities, List<Integer> secondPriorities,
                                       PriorityDirection direction) {
        for (int i = 0; i < firstPriorities.size(); i++) {
            int compared = Integer.compare(firstPriorities.get(i), secondPriorities.get(i));
            if (compared != 0) {
                return direction == PriorityDirection.LOWER_FIRST ? compared : -compared;
            }
        }
        return compareIds(first, second);
    }

    private static int compareIds(PromotionCombinationResult first, PromotionCombinationResult second) {
        List<UUID> firstIds = first.selectedPromotionApplications().stream()
                .map(PromotionApplication::promotionId).sorted().toList();
        List<UUID> secondIds = second.selectedPromotionApplications().stream()
                .map(PromotionApplication::promotionId).sorted().toList();
        for (int i = 0; i < firstIds.size(); i++) {
            int compared = firstIds.get(i).compareTo(secondIds.get(i));
            if (compared != 0) return compared;
        }
        return 0;
    }

    private record PairData(PromotionCompatibilityResult compatibility,
                            List<PromotionCompositionDecision> compositionDecisions) { }

    private record PairKey(UUID first, UUID second) {
        private PairKey {
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
            if (first.compareTo(second) > 0) {
                UUID swap = first;
                first = second;
                second = swap;
            }
        }
    }

    private static final class SearchBudgetExceeded extends RuntimeException { }
}
