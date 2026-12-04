package com.prism.pricing;

import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.DISJOINT_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.ORDER_WIDE;
import static com.prism.pricing.domain.PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.EXPLICIT_COMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.EXPLICIT_INCOMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.MISSING_DECISION;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Reason.SAME_EXCLUSIVITY_GROUP;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Status.COMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Status.INCOMPATIBLE;
import static com.prism.pricing.domain.PromotionCompatibilityResult.Status.UNRESOLVED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompatibilityResult;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionCompatibilityEvaluatorTest {

    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-07-01T00:00:00Z");
    private final PromotionCompatibilityEvaluator evaluator = new PromotionCompatibilityEvaluator();

    @Test
    void sameNonNullExclusivityGroupIsIncompatibleWithoutDecision() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, "exclusive");
        var second = promotion(PromotionType.FIXED_DISCOUNT, "exclusive");
        var result = evaluate(first, app(first, "line-a"), second, app(second, "line-b"), List.of());
        assertEquals(INCOMPATIBLE, result.status());
        assertEquals(SAME_EXCLUSIVITY_GROUP, result.reason());
        assertEquals(DISJOINT_LINES, result.overlapCase());
    }

    @Test
    void sharedExclusivityGroupOverridesExplicitCompatibleDecision() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, "exclusive");
        var second = promotion(PromotionType.FIXED_DISCOUNT, "exclusive");
        var decision = decision(first, second, OVERLAPPING_LINES,
                PromotionCompatibilityDecision.Decision.COMPATIBLE);

        var result = evaluate(first, app(first, "shared"), second, app(second, "shared"), List.of(decision));

        assertEquals(VERSION, decision.ruleSetVersionId());
        assertEquals(OVERLAPPING_LINES, decision.overlapCase());
        assertEquals(PromotionCompatibilityDecision.Decision.COMPATIBLE, decision.decision());
        assertEquals(INCOMPATIBLE, result.status());
        assertEquals(SAME_EXCLUSIVITY_GROUP, result.reason());
    }

    @Test
    void differentGroupsRequireAnExplicitVersionedCompatibleDecision() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, "group-a");
        var second = promotion(PromotionType.FIXED_DISCOUNT, "group-b");
        var decision = decision(first, second, DISJOINT_LINES, PromotionCompatibilityDecision.Decision.COMPATIBLE);
        var result = evaluate(first, app(first, "line-a"), second, app(second, "line-b"), List.of(decision));
        assertEquals(COMPATIBLE, result.status());
        assertEquals(EXPLICIT_COMPATIBLE, result.reason());
    }

    @Test
    void explicitIncompatibleDecisionRejectsThePair() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, null);
        var second = promotion(PromotionType.BUNDLE_PRICING, null);
        var decision = decision(first, second, OVERLAPPING_LINES, PromotionCompatibilityDecision.Decision.INCOMPATIBLE);
        var result = evaluate(first, app(first, "shared"), second, app(second, "shared"), List.of(decision));
        assertEquals(INCOMPATIBLE, result.status());
        assertEquals(EXPLICIT_INCOMPATIBLE, result.reason());
    }

    @Test
    void missingOrWrongVersionDecisionIsUnresolvedEvenWithNullGroups() {
        var first = promotion(PromotionType.FIXED_DISCOUNT, null);
        var second = promotion(PromotionType.PERCENTAGE_DISCOUNT, null);
        var stale = new PromotionCompatibilityDecision(UUID.randomUUID(), first.id(), second.id(),
                DISJOINT_LINES, PromotionCompatibilityDecision.Decision.COMPATIBLE);
        var result = evaluate(first, app(first, "line-a"), second, app(second, "line-b"), List.of(stale));
        assertEquals(UNRESOLVED, result.status());
        assertEquals(MISSING_DECISION, result.reason());
    }

    @Test
    void disjointLineApplicationsNeedTheirOwnExplicitDecision() {
        var first = promotion(PromotionType.BUNDLE_PRICING, null);
        var second = promotion(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE, null);
        var unresolved = evaluate(first, app(first, "a"), second, app(second, "b"), List.of());
        assertEquals(DISJOINT_LINES, unresolved.overlapCase());
        assertEquals(UNRESOLVED, unresolved.status());
    }

    @Test
    void orderWidePromotionRemainsOrderWideEvenWhenItsApplicationsHaveNoLines() {
        var order = promotion(PromotionType.ORDER_LEVEL_THRESHOLD, null);
        var item = promotion(PromotionType.PERCENTAGE_DISCOUNT, null);
        var result = evaluate(order, orderApp(order), item, app(item, "line-a"), List.of());
        assertEquals(ORDER_WIDE, result.overlapCase());
        assertEquals(UNRESOLVED, result.status());
    }

    @Test
    void differentTypesAreResolvedOnlyByAnExactPairDecisionAndOrderWideUsesSeparateCase() {
        var first = promotion(PromotionType.NTH_VISIT_IN_MONTH, null);
        var second = promotion(PromotionType.FIXED_DISCOUNT, null);
        var wrongCase = decision(first, second, DISJOINT_LINES, PromotionCompatibilityDecision.Decision.COMPATIBLE);
        var result = evaluate(first, orderApp(first), second, app(second, "line-a"), List.of(wrongCase));
        assertEquals(ORDER_WIDE, result.overlapCase());
        assertEquals(UNRESOLVED, result.status());
    }

    @Test
    void resultsAndDecisionKeysAreDeterministicRegardlessOfArgumentOrder() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, null);
        var second = promotion(PromotionType.FIXED_DISCOUNT, null);
        var decision = decision(second, first, OVERLAPPING_LINES, PromotionCompatibilityDecision.Decision.COMPATIBLE);
        var forward = evaluate(first, app(first, "same"), second, app(second, "same"), List.of(decision));
        var reverse = evaluate(second, app(second, "same"), first, app(first, "same"), List.of(decision));
        assertEquals(forward, reverse);
        assertEquals(COMPATIBLE, forward.status());
    }

    @Test
    void mismatchedApplicationsAndDuplicateDecisionsAreRejected() {
        var first = promotion(PromotionType.PERCENTAGE_DISCOUNT, null);
        var second = promotion(PromotionType.FIXED_DISCOUNT, null);
        var decision = decision(first, second, DISJOINT_LINES, PromotionCompatibilityDecision.Decision.COMPATIBLE);
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(first, app(second, "a"), second, app(second, "b"), List.of(decision)));
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(first, app(first, "a"), second, app(second, "b"), List.of(decision, decision)));
    }

    private PromotionCompatibilityResult evaluate(Promotion first, PromotionApplication firstApp,
                                                  Promotion second, PromotionApplication secondApp,
                                                  List<PromotionCompatibilityDecision> decisions) {
        return evaluator.evaluate(VERSION, first, firstApp, second, secondApp, decisions);
    }

    private static PromotionCompatibilityDecision decision(Promotion a, Promotion b,
                                                           PromotionCompatibilityDecision.OverlapCase overlap,
                                                           PromotionCompatibilityDecision.Decision decision) {
        return new PromotionCompatibilityDecision(VERSION, a.id(), b.id(), overlap, decision);
    }

    private static Promotion promotion(PromotionType type, String group) {
        PromotionConfiguration config = switch (type) {
            case PERCENTAGE_DISCOUNT -> new PromotionConfiguration.PercentageDiscount(List.of(product("p")), 1000);
            case FIXED_DISCOUNT -> new PromotionConfiguration.FixedDiscount(List.of(product("p")), 10);
            case BUY_X_GET_Y_CHEAPEST_FREE -> new PromotionConfiguration.BuyXGetY(
                    1, 1, true, List.of(product("buy")), List.of(product("get")));
            case BUNDLE_PRICING -> new PromotionConfiguration.BundlePricing(
                    List.of(new PromotionConfiguration.BundleComponent(product("p"), 1)), 10);
            case ORDER_LEVEL_THRESHOLD -> new PromotionConfiguration.OrderThreshold(
                    1, new PromotionConfiguration.FixedAmount(10));
            case NTH_VISIT_IN_MONTH -> new PromotionConfiguration.NthVisitInMonth(
                    1, new PromotionConfiguration.FixedAmount(10));
        };
        return new Promotion(UUID.randomUUID(), type, 1, Optional.ofNullable(group), START, END, false, config);
    }

    private static PromotionApplication app(Promotion promotion, String lineId) {
        return new PromotionApplication(promotion.id(), 1, List.of(lineId), Map.of(lineId, 1L), 0);
    }

    private static PromotionApplication orderApp(Promotion promotion) {
        return new PromotionApplication(promotion.id(), 1, List.of(), Map.of(), 1);
    }

    private static PromotionConfiguration.Target product(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, id);
    }
}
