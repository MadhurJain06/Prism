package com.prism.pricing;

import static com.prism.pricing.domain.PromotionCompatibilityDecision.Decision.COMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.Decision.INCOMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.DISJOINT_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.EXPLICIT_COMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.EXPLICIT_INCOMPATIBLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PriorityDirection;
import com.prism.pricing.domain.PricingCandidate;
import com.prism.pricing.domain.PricingOptimizationResult;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompatibilityResult;
import com.prism.pricing.domain.PromotionCompositionDecision;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PricingOptimizerTest {

    private static final UUID VERSION = new UUID(1, 1);
    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-07-01T00:00:00Z");
    private final PricingOptimizer optimizer = new PricingOptimizer();

    @Test
    void exactSearchFindsGlobalOptimumInsteadOfGreedyBestSingle() {
        Cart cart = cart(line("a", 100), line("b", 80), line("c", 80));
        PricingCandidate a = candidate(1, 1, "a", 100);
        PricingCandidate b = candidate(2, 1, "b", 80);
        PricingCandidate c = candidate(3, 1, "c", 80);
        var decisions = List.of(pairDecision(a, b, DISJOINT_LINES, INCOMPATIBLE),
                pairDecision(a, c, DISJOINT_LINES, INCOMPATIBLE),
                pairDecision(b, c, DISJOINT_LINES, COMPATIBLE));

        var result = optimize(cart, List.of(a, b, c), decisions,
                List.of(composition(b, c, DISJOINT_LINES)), Optional.empty(), 100);

        assertEquals(PricingOptimizationResult.Outcome.SUCCESS, result.outcome());
        assertEquals(List.of(b.application().promotionId(), c.application().promotionId()), selectedIds(result));
        assertEquals(100, result.selectedCombination().orElseThrow().finalTotalMinor());
    }

    @Test
    void incompatibleAndUnresolvedPairsAreNonCombinableAndExplained() {
        Cart cart = cart(line("a", 100), line("b", 100));
        PricingCandidate a = candidate(1, 1, "a", 70);
        PricingCandidate b = candidate(2, 1, "b", 60);
        PricingCandidate c = candidate(3, 1, "a", 50);
        var result = optimize(cart, List.of(a, b, c),
                List.of(pairDecision(a, c, OVERLAPPING_LINES, INCOMPATIBLE)), List.of(), Optional.empty(), 100);

        assertEquals(PricingOptimizationResult.Outcome.SUCCESS, result.outcome());
        assertEquals(List.of(a.application().promotionId()), selectedIds(result));
        assertTrue(result.rejectedPairs().stream().anyMatch(pair -> pair.reason()
                == com.prism.pricing.domain.PromotionCombinationResult.RejectionReason.INCOMPATIBLE));
        assertTrue(result.rejectedPairs().stream().anyMatch(pair -> pair.reason()
                == com.prism.pricing.domain.PromotionCombinationResult.RejectionReason.UNRESOLVED_COMPATIBILITY));
    }

    @Test
    void compatiblePairWithoutCompositionDecisionIsRejected() {
        Cart cart = cart(line("a", 100), line("b", 100));
        PricingCandidate a = candidate(1, 1, "a", 70);
        PricingCandidate b = candidate(2, 1, "b", 60);
        var result = optimize(cart, List.of(a, b),
                List.of(pairDecision(a, b, DISJOINT_LINES, COMPATIBLE)), List.of(), Optional.empty(), 100);

        assertTrue(result.rejectedPairs().stream().anyMatch(pair -> pair.reason()
                == com.prism.pricing.domain.PromotionCombinationResult.RejectionReason.MISSING_COMPOSITION_DECISION));
        assertFalse(result.selectedCombination().orElseThrow().selectedPromotionApplications().size() == 2);
    }

    @Test
    void explicitPriorityDirectionsChooseTheirLexicographicPriorityVectorWinner() {
        Cart cart = cart(line("a", 100), line("b", 100));
        PricingCandidate lower = candidate(1, 2, "a", 40);
        PricingCandidate higher = candidate(2, 8, "b", 40);

        var lowFirst = optimize(cart, List.of(higher, lower), List.of(), List.of(),
                Optional.of(PriorityDirection.LOWER_FIRST), 20);
        var highFirst = optimize(cart, List.of(lower, higher), List.of(), List.of(),
                Optional.of(PriorityDirection.HIGHER_FIRST), 20);

        assertEquals(List.of(lower.application().promotionId()), selectedIds(lowFirst));
        assertEquals(List.of(higher.application().promotionId()), selectedIds(highFirst));
    }

    @Test
    void equalPriorityVectorsNeedNoDirectionAndStableIdsBreakTheTie() {
        Cart cart = cart(line("a", 100), line("b", 100));
        PricingCandidate first = candidate(1, 3, "a", 40);
        PricingCandidate second = candidate(2, 3, "b", 40);
        var result = optimize(cart, List.of(second, first), List.of(), List.of(), Optional.empty(), 20);

        assertEquals(PricingOptimizationResult.Outcome.SUCCESS, result.outcome());
        assertEquals(List.of(first.application().promotionId()), selectedIds(result));
    }

    @Test
    void differingPriorityVectorsWithoutDirectionReturnUnresolvedPriority() {
        Cart cart = cart(line("a", 100), line("b", 100));
        PricingCandidate first = candidate(1, 2, "a", 40);
        PricingCandidate second = candidate(2, 8, "b", 40);
        var result = optimize(cart, List.of(first, second), List.of(), List.of(), Optional.empty(), 20);

        assertEquals(PricingOptimizationResult.Outcome.UNRESOLVED_PRIORITY, result.outcome());
        assertTrue(result.selectedCombination().isEmpty());
    }

    @Test
    void equalLowerBoundIsNotPrunedBeforePriorityTieBreakCanImprove() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        PricingCandidate a = candidate(1, 5, "a", 5);
        PricingCandidate b = candidate(2, 9, "b", 5);
        PricingCandidate c = candidate(3, 1, "c", 5);
        List<PromotionCompatibilityDecision> compatibility = List.of(
                pairDecision(a, b, DISJOINT_LINES, COMPATIBLE),
                pairDecision(a, c, DISJOINT_LINES, COMPATIBLE),
                pairDecision(b, c, DISJOINT_LINES, INCOMPATIBLE));
        List<PromotionCompositionDecision> composition = List.of(
                composition(a, b, DISJOINT_LINES), composition(a, c, DISJOINT_LINES));

        var result = optimize(cart, List.of(a, b, c), compatibility, composition,
                Optional.of(PriorityDirection.LOWER_FIRST), 30);

        assertEquals(List.of(a.application().promotionId(), c.application().promotionId()), selectedIds(result));
    }

    @Test
    void stateBudgetCountsRootAndTerminalAndNeverReturnsIncumbentOnExhaustion() {
        Cart cart = cart(line("a", 100));
        PricingCandidate candidate = candidate(1, 1, "a", 30);
        var exactBoundary = optimize(cart, List.of(candidate), List.of(), List.of(), Optional.empty(), 3);
        assertEquals(PricingOptimizationResult.Outcome.SUCCESS, exactBoundary.outcome());
        assertEquals(3, exactBoundary.visitedStates());

        var exhausted = optimize(cart, List.of(candidate), List.of(), List.of(), Optional.empty(), 2);
        assertEquals(PricingOptimizationResult.Outcome.PRICING_SEARCH_BUDGET_EXCEEDED, exhausted.outcome());
        assertEquals(2, exhausted.visitedStates());
        assertTrue(exhausted.selectedCombination().isEmpty());
    }

    @Test
    void emptyAndSingleCandidateInputsAreValid() {
        Cart cart = cart(line("a", 100));
        var empty = optimize(cart, List.of(), List.of(), List.of(), Optional.empty(), 1);
        assertEquals(0, empty.selectedCombination().orElseThrow().totalDiscountMinor());
        assertEquals(100, empty.selectedCombination().orElseThrow().finalTotalMinor());

        PricingCandidate candidate = candidate(1, 1, "a", 30);
        var single = optimize(cart, List.of(candidate), List.of(), List.of(), Optional.empty(), 3);
        assertEquals(List.of(candidate.application().promotionId()), selectedIds(single));
    }

    @Test
    void duplicateCandidatesAndMismatchedApplicationIdsAreRejected() {
        Cart cart = cart(line("a", 100));
        PricingCandidate candidate = candidate(1, 1, "a", 10);
        assertThrows(IllegalArgumentException.class, () -> optimize(cart,
                List.of(candidate, candidate), List.of(), List.of(), Optional.empty(), 20));

        Promotion promotion = candidate.promotion();
        PromotionApplication wrongApplication = app(id(2), "a", 10);
        assertThrows(IllegalArgumentException.class, () -> new PricingCandidate(promotion, wrongApplication));
    }

    @Test
    void reorderedInputsProduceIdenticalDeterministicResult() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        PricingCandidate a = candidate(1, 1, "a", 10);
        PricingCandidate b = candidate(2, 1, "b", 20);
        PricingCandidate c = candidate(3, 1, "c", 30);
        List<PricingCandidate> candidates = List.of(a, b, c);
        List<PromotionCompatibilityDecision> compatibility = List.of(
                pairDecision(a, b, DISJOINT_LINES, COMPATIBLE),
                pairDecision(a, c, DISJOINT_LINES, COMPATIBLE),
                pairDecision(b, c, DISJOINT_LINES, COMPATIBLE));
        List<PromotionCompositionDecision> composition = List.of(
                composition(a, b, DISJOINT_LINES), composition(a, c, DISJOINT_LINES),
                composition(b, c, DISJOINT_LINES));
        List<PricingCandidate> reversedCandidates = new ArrayList<>(candidates);
        List<PromotionCompatibilityDecision> reversedCompatibility = new ArrayList<>(compatibility);
        List<PromotionCompositionDecision> reversedComposition = new ArrayList<>(composition);
        Collections.reverse(reversedCandidates);
        Collections.reverse(reversedCompatibility);
        Collections.reverse(reversedComposition);

        var normal = optimize(cart, candidates, compatibility, composition, Optional.empty(), 100);
        var reversed = optimize(cart, reversedCandidates, reversedCompatibility, reversedComposition,
                Optional.empty(), 100);

        assertEquals(normal, reversed);
    }

    private PricingOptimizationResult optimize(Cart cart, List<PricingCandidate> candidates,
                                               List<PromotionCompatibilityDecision> compatibility,
                                               List<PromotionCompositionDecision> composition,
                                               Optional<PriorityDirection> direction, long budget) {
        return optimizer.optimize(VERSION, cart, candidates, compatibility, composition, direction, budget);
    }

    private static List<UUID> selectedIds(PricingOptimizationResult result) {
        return result.selectedCombination().orElseThrow().selectedPromotionApplications().stream()
                .map(PromotionApplication::promotionId).toList();
    }

    private static PricingCandidate candidate(long id, int priority, String lineId, long discount) {
        Promotion promotion = new Promotion(id(id), PromotionType.FIXED_DISCOUNT, priority, Optional.empty(),
                START, END, false, new PromotionConfiguration.FixedDiscount(List.of(product("product-" + lineId)), discount));
        return new PricingCandidate(promotion, app(promotion.id(), lineId, discount));
    }

    private static PromotionCompatibilityDecision pairDecision(
            PricingCandidate a, PricingCandidate b, PromotionCompatibilityDecision.OverlapCase overlap,
            PromotionCompatibilityDecision.Decision decision) {
        return new PromotionCompatibilityDecision(VERSION, a.promotion().id(), b.promotion().id(), overlap, decision);
    }

    private static PromotionCompositionDecision composition(
            PricingCandidate a, PricingCandidate b, PromotionCompatibilityDecision.OverlapCase overlap) {
        return new PromotionCompositionDecision(VERSION, a.promotion().id(), b.promotion().id(), overlap,
                PromotionCompositionDecision.Policy.ADDITIVE_CAPPED);
    }

    private static PromotionApplication app(UUID id, String lineId, long discount) {
        return new PromotionApplication(id, discount, List.of(lineId), Map.of(lineId, discount), 0);
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static PromotionConfiguration.Target product(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, id);
    }

    private static Cart cart(CartItem... items) {
        return new Cart("USD", List.of(items));
    }

    private static CartItem line(String id, long value) {
        return new CartItem(id, "product-" + id, Optional.empty(), 1, value);
    }
}
