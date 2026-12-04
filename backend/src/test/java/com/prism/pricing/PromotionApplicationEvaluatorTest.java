package com.prism.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionEligibility;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionApplicationEvaluatorTest {

    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-07-01T00:00:00Z");
    private final PromotionApplicationEvaluator evaluator = new PromotionApplicationEvaluator();

    @Test
    void percentageUsesIntegerFloorPerEligibleLineAndDoesNotMutateCart() {
        Cart cart = cart(item("a", "p1", "c1", 3, 101), item("b", "p2", "c2", 1, 99));
        var result = apply(PromotionType.PERCENTAGE_DISCOUNT,
                new PromotionConfiguration.PercentageDiscount(List.of(product("p1")), 3333), cart);
        assertEquals(100, result.totalDiscountMinor());
        assertEquals(Map.of("a", 100L), result.lineDiscountAllocationsMinor());
        assertEquals(402, cart.originalTotalMinor());
    }

    @Test
    void fixedDiscountAppliesPerUnitAndCapsEachUnitAtPrice() {
        Cart cart = cart(item("a", "p1", "c1", 3, 40), item("b", "p1", "c1", 2, 200));
        var result = apply(PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(product("p1")), 75), cart);
        assertEquals(270, result.totalDiscountMinor());
        assertEquals(Map.of("a", 120L, "b", 150L), result.lineDiscountAllocationsMinor());
    }

    @Test
    void buyGetRepeatsAndSelectsCheapestRewardUnitsWithOverlapKeptDistinct() {
        Cart cart = cart(item("overlap", "p1", "c1", 2, 10), item("reward", "p2", "c2", 2, 30));
        var repeatable = apply(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE,
                new PromotionConfiguration.BuyXGetY(1, 1, true,
                        List.of(product("p1")), List.of(category("c1"), product("p2"))), cart);
        assertEquals(60, repeatable.totalDiscountMinor());
        assertEquals(Map.of("reward", 60L), repeatable.lineDiscountAllocationsMinor());

        var once = apply(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE,
                new PromotionConfiguration.BuyXGetY(1, 1, false,
                        List.of(product("p1")), List.of(category("c1"), product("p2"))), cart);
        assertEquals(10, once.totalDiscountMinor());
        assertEquals(Map.of("overlap", 10L), once.lineDiscountAllocationsMinor());
    }

    @Test
    void buyGetCannotReuseOverlappingUnitsAndHandlesMultipleQuantities() {
        Cart cart = cart(item("a", "p1", "c1", 3, 70));
        var result = apply(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE,
                new PromotionConfiguration.BuyXGetY(1, 1, true,
                        List.of(product("p1")), List.of(category("c1"))), cart);
        assertEquals(70, result.totalDiscountMinor());
        assertEquals(Map.of("a", 70L), result.lineDiscountAllocationsMinor());
    }

    @Test
    void bundlePricesMultipleInstancesAndDistributesRemaindersByLargestFractionThenLineId() {
        Cart cart = cart(item("a", "p1", "c1", 2, 100), item("b", "p2", "c2", 2, 200));
        var result = apply(PromotionType.BUNDLE_PRICING,
                new PromotionConfiguration.BundlePricing(List.of(
                        component(product("p1"), 1), component(product("p2"), 1)), 199), cart);
        assertEquals(202, result.totalDiscountMinor());
        assertEquals(Map.of("a", 68L, "b", 134L), result.lineDiscountAllocationsMinor());
    }

    @Test
    void orderThresholdIsOrderLevelAndCapsFixedDiscountAtCartValue() {
        Cart cart = cart(item("a", "p1", "c1", 1, 500));
        var result = apply(PromotionType.ORDER_LEVEL_THRESHOLD,
                new PromotionConfiguration.OrderThreshold(500, new PromotionConfiguration.FixedAmount(700)), cart);
        assertEquals(500, result.totalDiscountMinor());
        assertEquals(500, result.orderLevelDiscountMinor());
        assertEquals(Map.of(), result.lineDiscountAllocationsMinor());
        assertEquals(List.of(), result.affectedLineIds());
    }

    @Test
    void nthVisitSupportsConfiguredPercentageAndFixedMechanics() {
        Cart cart = cart(item("a", "p1", "c1", 2, 125));
        var percent = apply(PromotionType.NTH_VISIT_IN_MONTH,
                new PromotionConfiguration.NthVisitInMonth(4,
                        new PromotionConfiguration.PercentageAmount(2500)), cart);
        var fixed = apply(PromotionType.NTH_VISIT_IN_MONTH,
                new PromotionConfiguration.NthVisitInMonth(4,
                        new PromotionConfiguration.FixedAmount(75)), cart);
        assertEquals(62, percent.orderLevelDiscountMinor());
        assertEquals(75, fixed.orderLevelDiscountMinor());
    }

    @Test
    void requiresMatchingEligibleProofAndDetectsArithmeticOverflow() {
        Promotion promotion = promotion(PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(product("p1")), 1));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.apply(promotion, cart(item("a", "p1", "c1", 1, 10)),
                        PromotionEligibility.ineligible(promotion.id(),
                                java.util.Set.of(PromotionEligibility.RejectionReason.CART_TARGET_NOT_PRESENT))));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.apply(promotion, cart(item("a", "p1", "c1", 1, 10)),
                        PromotionEligibility.eligible(UUID.randomUUID())));
        assertThrows(ArithmeticException.class, () -> cart(
                item("a", "p1", "c1", Integer.MAX_VALUE, Long.MAX_VALUE),
                item("b", "p1", "c1", 1, Long.MAX_VALUE)).originalTotalMinor());
        assertThrows(ArithmeticException.class, () -> apply(PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(product("p1")), Long.MAX_VALUE),
                cart(item("a", "p1", "c1", Integer.MAX_VALUE, Long.MAX_VALUE))));
    }

    private PromotionApplication apply(PromotionType type, PromotionConfiguration config, Cart cart) {
        Promotion promotion = promotion(type, config);
        return evaluator.apply(promotion, cart, PromotionEligibility.eligible(promotion.id()));
    }

    private static Promotion promotion(PromotionType type, PromotionConfiguration config) {
        return new Promotion(UUID.randomUUID(), type, 1, Optional.empty(), START, END, false, config);
    }

    private static PromotionConfiguration.Target product(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, id);
    }

    private static PromotionConfiguration.Target category(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.CATEGORY, id);
    }

    private static PromotionConfiguration.BundleComponent component(PromotionConfiguration.Target target, int quantity) {
        return new PromotionConfiguration.BundleComponent(target, quantity);
    }

    private static Cart cart(CartItem... items) {
        return new Cart("USD", List.of(items));
    }

    private static CartItem item(String lineId, String product, String category, int quantity, long price) {
        return new CartItem(lineId, product, Optional.of(category), quantity, price);
    }
}
