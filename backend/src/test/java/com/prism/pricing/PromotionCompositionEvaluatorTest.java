package com.prism.pricing;

import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.DISJOINT_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.ORDER_WIDE;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.EXPLICIT_COMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Status.COMPATIBLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionCombinationResult;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompatibilityResult;
import com.prism.pricing.domain.PromotionCompositionDecision;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionCompositionEvaluatorTest {

    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final PromotionCompositionEvaluator evaluator = new PromotionCompositionEvaluator();

    @Test
    void singlePromotionNeedsNoPairDecisions() {
        Cart cart = cart(line("a", 100));
        var result = evaluator.compose(VERSION, cart, List.of(app(id(1), Map.of("a", 70L), 0)),
                List.of(), List.of());
        assertEquals(PromotionCombinationResult.Status.ACCEPTED, result.status());
        assertEquals(70, result.totalDiscountMinor());
        assertEquals(30, result.finalTotalMinor());
    }

    @Test
    void lineDiscountsAreSummedPerLineAndCappedAtOriginalLineValue() {
        Cart cart = cart(line("a", 100), line("b", 40));
        var first = app(id(1), Map.of("a", 80L), 0);
        var second = app(id(2), Map.of("a", 80L, "b", 10L), 0);
        var result = compose(cart, first, second, DISJOINT_LINES);
        assertEquals(Map.of("a", 100L, "b", 10L), result.lineDiscountAllocationsMinor());
        assertEquals(110, result.totalDiscountMinor());
        assertEquals(30, result.finalTotalMinor());
    }

    @Test
    void lineDiscountsAreAppliedBeforeOrderDiscountsAndOrderDiscountIsCapped() {
        Cart cart = cart(line("a", 60), line("b", 40));
        var lineApp = app(id(1), Map.of("a", 50L), 0);
        var orderApp = app(id(2), Map.of(), 80);
        var result = compose(cart, lineApp, orderApp, ORDER_WIDE);
        assertEquals(50, result.lineDiscountAllocationsMinor().get("a"));
        assertEquals(50, result.orderLevelDiscountMinor());
        assertEquals(100, result.totalDiscountMinor());
        assertEquals(0, result.finalTotalMinor());
    }

    @Test
    void missingCompatibilityOrCompositionDecisionRejectsTheWholePair() {
        Cart cart = cart(line("a", 100));
        var first = app(id(1), Map.of("a", 20L), 0);
        var second = app(id(2), Map.of("a", 10L), 0);
        var missingCompatibility = evaluator.compose(VERSION, cart, List.of(first, second), List.of(), List.of());
        assertRejected(missingCompatibility, PromotionCombinationResult.RejectionReason.MISSING_COMPATIBILITY_RESULT);

        var missingComposition = evaluator.compose(VERSION, cart, List.of(first, second),
                List.of(compatible(first.promotionId(), second.promotionId(), OVERLAPPING_LINES)), List.of());
        assertRejected(missingComposition, PromotionCombinationResult.RejectionReason.MISSING_COMPOSITION_DECISION);
    }

    @Test
    void incompatibleOrUnresolvedCompatibilityCannotBeOverriddenByCompositionDecision() {
        Cart cart = cart(line("a", 100));
        var first = app(id(1), Map.of("a", 20L), 0);
        var second = app(id(2), Map.of("a", 10L), 0);
        var incompatible = new PromotionCompatibilityResult(VERSION, first.promotionId(), second.promotionId(),
                OVERLAPPING_LINES, PromotionCompatibilityResult.Status.INCOMPATIBLE,
                PromotionCompatibilityResult.Reason.EXPLICIT_INCOMPATIBLE);
        var composition = composition(first.promotionId(), second.promotionId(), OVERLAPPING_LINES);
        var result = evaluator.compose(VERSION, cart, List.of(first, second), List.of(incompatible), List.of(composition));
        assertRejected(result, PromotionCombinationResult.RejectionReason.INCOMPATIBLE);
    }

    @Test
    void checkedArithmeticRejectsOverflowAndInputsRemainUnchanged() {
        Cart cart = cart(line("a", Long.MAX_VALUE));
        Map<String, Long> originalMap = Map.of("a", 70L);
        List<PromotionApplication> originalList = List.of(app(id(1), originalMap, 0));
        evaluator.compose(VERSION, cart, originalList, List.of(), List.of());
        assertEquals(Map.of("a", 70L), originalList.getFirst().lineDiscountAllocationsMinor());
        assertEquals(Long.MAX_VALUE, cart.originalTotalMinor());

        var first = app(id(1), Map.of("a", Long.MAX_VALUE), 0);
        var second = app(id(2), Map.of("a", Long.MAX_VALUE), 0);
        assertThrows(ArithmeticException.class,
                () -> compose(cart, first, second, OVERLAPPING_LINES));
    }

    @Test
    void threePromotionsComposeWhenEveryPairIsExplicitlyAuthorized() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        List<PromotionApplication> applications = List.of(
                app(id(1), Map.of("a", 10L), 0),
                app(id(2), Map.of("b", 20L), 0),
                app(id(3), Map.of("c", 30L), 0));

        var result = evaluator.compose(VERSION, cart, applications,
                compatiblePairs(applications, DISJOINT_LINES), compositionPairs(applications, DISJOINT_LINES));

        assertEquals(PromotionCombinationResult.Status.ACCEPTED, result.status());
        assertEquals(3, result.selectedPromotionApplications().size());
        assertEquals(60, result.totalDiscountMinor());
        assertEquals(240, result.finalTotalMinor());
    }

    @Test
    void threePromotionCombinationIsWhollyRejectedWhenOneCompositionDecisionIsMissing() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        List<PromotionApplication> applications = threeLineApplications();
        List<PromotionCompositionDecision> decisions = new ArrayList<>(compositionPairs(applications, DISJOINT_LINES));
        decisions.remove(0);

        var result = evaluator.compose(VERSION, cart, applications,
                compatiblePairs(applications, DISJOINT_LINES), decisions);

        assertRejected(result, PromotionCombinationResult.RejectionReason.MISSING_COMPOSITION_DECISION);
        assertEquals(1, result.rejectedPairs().size());
    }

    @Test
    void threePromotionCombinationIsWhollyRejectedWhenOnePairIsIncompatible() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        List<PromotionApplication> applications = threeLineApplications();
        List<PromotionCompatibilityResult> results = new ArrayList<>(compatiblePairs(applications, DISJOINT_LINES));
        var pair = pair(applications.getFirst(), applications.get(1));
        results.set(0, new PromotionCompatibilityResult(VERSION, pair[0], pair[1], DISJOINT_LINES,
                PromotionCompatibilityResult.Status.INCOMPATIBLE,
                PromotionCompatibilityResult.Reason.EXPLICIT_INCOMPATIBLE));

        var result = evaluator.compose(VERSION, cart, applications, results,
                compositionPairs(applications, DISJOINT_LINES));

        assertRejected(result, PromotionCombinationResult.RejectionReason.INCOMPATIBLE);
        assertEquals(1, result.rejectedPairs().size());
    }

    @Test
    void multipleOrderLevelDiscountsAreSummedAndCappedAtRemainingCartValue() {
        Cart cart = cart(line("a", 100));
        var first = app(id(1), Map.of(), 70);
        var second = app(id(2), Map.of(), 60);
        var result = compose(cart, first, second, ORDER_WIDE);

        assertEquals(100, result.orderLevelDiscountMinor());
        assertEquals(100, result.totalDiscountMinor());
        assertEquals(0, result.finalTotalMinor());
    }

    @Test
    void resultIsIndependentOfApplicationAndDecisionInputOrder() {
        Cart cart = cart(line("a", 100), line("b", 100), line("c", 100));
        List<PromotionApplication> applications = threeLineApplications();
        List<PromotionCompatibilityResult> compatibility = compatiblePairs(applications, DISJOINT_LINES);
        List<PromotionCompositionDecision> composition = compositionPairs(applications, DISJOINT_LINES);
        List<PromotionApplication> reversedApplications = new ArrayList<>(applications);
        List<PromotionCompatibilityResult> reversedCompatibility = new ArrayList<>(compatibility);
        List<PromotionCompositionDecision> reversedComposition = new ArrayList<>(composition);
        Collections.reverse(reversedApplications);
        Collections.reverse(reversedCompatibility);
        Collections.reverse(reversedComposition);

        var normal = evaluator.compose(VERSION, cart, applications, compatibility, composition);
        var reversed = evaluator.compose(VERSION, cart, reversedApplications,
                reversedCompatibility, reversedComposition);

        assertEquals(normal, reversed);
    }

    @Test
    void duplicatePromotionIdsAreExplicitlyRejected() {
        Cart cart = cart(line("a", 100));
        var duplicateId = app(id(1), Map.of("a", 5L), 0);
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.compose(VERSION, cart, List.of(duplicateId, duplicateId), List.of(), List.of()));
    }

    @Test
    void duplicateMatchingCompatibilityOrCompositionDecisionsAreExplicitlyRejected() {
        Cart cart = cart(line("a", 100));
        var first = app(id(1), Map.of("a", 5L), 0);
        var second = app(id(2), Map.of("a", 5L), 0);
        var compatibility = compatible(first.promotionId(), second.promotionId(), OVERLAPPING_LINES);
        var composition = composition(first.promotionId(), second.promotionId(), OVERLAPPING_LINES);

        assertThrows(IllegalArgumentException.class, () -> evaluator.compose(VERSION, cart, List.of(first, second),
                List.of(compatibility, compatibility), List.of(composition)));
        assertThrows(IllegalArgumentException.class, () -> evaluator.compose(VERSION, cart, List.of(first, second),
                List.of(compatibility), List.of(composition, composition)));
    }

    @Test
    void emptyCombinationReturnsOriginalTotalWithZeroDiscount() {
        Cart cart = cart(line("a", 100), line("b", 25));
        var result = evaluator.compose(VERSION, cart, List.of(), List.of(), List.of());

        assertEquals(PromotionCombinationResult.Status.ACCEPTED, result.status());
        assertEquals(125, result.originalTotalMinor());
        assertEquals(0, result.totalDiscountMinor());
        assertEquals(125, result.finalTotalMinor());
    }

    @Test
    void orderLevelAndOriginalCartTotalOverflowAreChecked() {
        Cart maxCart = cart(line("a", Long.MAX_VALUE));
        var first = app(id(1), Map.of(), Long.MAX_VALUE);
        var second = app(id(2), Map.of(), Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> compose(maxCart, first, second, ORDER_WIDE));

        Cart overflowingCart = cart(line("a", Long.MAX_VALUE), line("b", 1));
        assertThrows(ArithmeticException.class,
                () -> evaluator.compose(VERSION, overflowingCart, List.of(), List.of(), List.of()));
    }

    @Test
    void evaluatorDoesNotModifyMutableCallerOwnedInputs() {
        Cart cart = cart(line("a", 100));
        Map<String, Long> sourceMap = new HashMap<>();
        sourceMap.put("a", 10L);
        var first = app(id(1), sourceMap, 0);
        var second = app(id(2), Map.of("a", 20L), 0);
        var compatibility = compatible(first.promotionId(), second.promotionId(), OVERLAPPING_LINES);
        var composition = composition(first.promotionId(), second.promotionId(), OVERLAPPING_LINES);
        List<PromotionApplication> applications = new ArrayList<>(List.of(first, second));
        List<PromotionCompatibilityResult> compatibilityResults = new ArrayList<>(List.of(compatibility));
        List<PromotionCompositionDecision> compositionDecisions = new ArrayList<>(List.of(composition));
        var applicationsBefore = List.copyOf(applications);
        var compatibilityBefore = List.copyOf(compatibilityResults);
        var compositionBefore = List.copyOf(compositionDecisions);
        var mapBefore = Map.copyOf(sourceMap);

        evaluator.compose(VERSION, cart, applications, compatibilityResults, compositionDecisions);

        assertEquals(applicationsBefore, applications);
        assertEquals(compatibilityBefore, compatibilityResults);
        assertEquals(compositionBefore, compositionDecisions);
        assertEquals(mapBefore, sourceMap);
        assertEquals(Map.of("a", 10L), first.lineDiscountAllocationsMinor());
    }

    private PromotionCombinationResult compose(Cart cart, PromotionApplication first,
                                                PromotionApplication second,
                                                PromotionCompatibilityDecision.OverlapCase overlapCase) {
        return evaluator.compose(VERSION, cart, List.of(first, second),
                List.of(compatible(first.promotionId(), second.promotionId(), overlapCase)),
                List.of(composition(first.promotionId(), second.promotionId(), overlapCase)));
    }

    private static void assertRejected(PromotionCombinationResult result,
                                       PromotionCombinationResult.RejectionReason reason) {
        assertEquals(PromotionCombinationResult.Status.REJECTED, result.status());
        assertEquals(0, result.totalDiscountMinor());
        assertEquals(List.of(reason), result.rejectedPairs().stream()
                .map(PromotionCombinationResult.RejectedPair::reason).toList());
        assertEquals(List.of(), result.selectedPromotionApplications());
    }

    private static PromotionCompatibilityResult compatible(
            UUID first, UUID second, PromotionCompatibilityDecision.OverlapCase overlapCase) {
        return new PromotionCompatibilityResult(VERSION, first, second, overlapCase, COMPATIBLE, EXPLICIT_COMPATIBLE);
    }

    private static List<PromotionApplication> threeLineApplications() {
        return List.of(app(id(1), Map.of("a", 10L), 0),
                app(id(2), Map.of("b", 20L), 0), app(id(3), Map.of("c", 30L), 0));
    }

    private static List<PromotionCompatibilityResult> compatiblePairs(
            List<PromotionApplication> applications, PromotionCompatibilityDecision.OverlapCase overlapCase) {
        List<PromotionCompatibilityResult> results = new ArrayList<>();
        for (int i = 0; i < applications.size(); i++) {
            for (int j = i + 1; j < applications.size(); j++) {
                results.add(compatible(applications.get(i).promotionId(), applications.get(j).promotionId(), overlapCase));
            }
        }
        return List.copyOf(results);
    }

    private static List<PromotionCompositionDecision> compositionPairs(
            List<PromotionApplication> applications, PromotionCompatibilityDecision.OverlapCase overlapCase) {
        List<PromotionCompositionDecision> decisions = new ArrayList<>();
        for (int i = 0; i < applications.size(); i++) {
            for (int j = i + 1; j < applications.size(); j++) {
                decisions.add(composition(applications.get(i).promotionId(),
                        applications.get(j).promotionId(), overlapCase));
            }
        }
        return List.copyOf(decisions);
    }

    private static UUID[] pair(PromotionApplication first, PromotionApplication second) {
        UUID a = first.promotionId();
        UUID b = second.promotionId();
        return a.compareTo(b) <= 0 ? new UUID[] {a, b} : new UUID[] {b, a};
    }

    private static PromotionCompositionDecision composition(
            UUID first, UUID second, PromotionCompatibilityDecision.OverlapCase overlapCase) {
        return new PromotionCompositionDecision(VERSION, first, second, overlapCase,
                PromotionCompositionDecision.Policy.ADDITIVE_CAPPED);
    }

    private static PromotionApplication app(UUID id, Map<String, Long> lineAllocations, long orderLevel) {
        long lineTotal = lineAllocations.values().stream().mapToLong(Long::longValue).reduce(0, Math::addExact);
        List<String> affected = List.copyOf(lineAllocations.keySet());
        return new PromotionApplication(id, Math.addExact(lineTotal, orderLevel), affected, lineAllocations, orderLevel);
    }

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static Cart cart(CartItem... items) {
        return new Cart("USD", List.of(items));
    }

    private static CartItem line(String id, long valueMinor) {
        return new CartItem(id, "product-" + id, Optional.empty(), 1, valueMinor);
    }
}
