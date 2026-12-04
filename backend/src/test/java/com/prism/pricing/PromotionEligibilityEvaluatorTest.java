package com.prism.pricing;

import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.BUNDLE_COMPONENTS_NOT_MET;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.BUY_GET_QUANTITY_NOT_MET;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.CART_TARGET_NOT_PRESENT;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.CUSTOMER_REQUIRED;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.ORDER_THRESHOLD_NOT_MET;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.OUTSIDE_VALIDITY_WINDOW;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.RECENT_REDEMPTION_LIMIT;
import static com.prism.pricing.domain.PromotionEligibility.RejectionReason.VISIT_COUNT_NOT_MET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PricingContext;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionEligibility;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionEligibilityEvaluatorTest {

    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-07-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");

    private final PromotionEligibilityEvaluator evaluator = new PromotionEligibilityEvaluator();

    @Test
    void matchesProductAndCategoryDiscountTargets() {
        Promotion percentage = promotion(PromotionType.PERCENTAGE_DISCOUNT,
                new PromotionConfiguration.PercentageDiscount(List.of(product("p1")), 1500));
        Promotion fixed = promotion(PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(category("c1")), 125));

        assertTrue(evaluate(percentage, NOW, cart(item("p1", "c9", 1, 100))).eligible());
        assertTrue(evaluate(fixed, NOW, cart(item("p9", "c1", 1, 100))).eligible());
        assertRejected(percentage, NOW, cart(item("p9", "c9", 1, 100)), CART_TARGET_NOT_PRESENT);
    }

    @Test
    void validityWindowIncludesStartAndExcludesEnd() {
        Promotion promotion = promotion(PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(product("p1")), 50));
        Cart cart = cart(item("p1", "c1", 1, 100));

        assertTrue(evaluate(promotion, START, cart).eligible());
        assertRejected(promotion, END, cart, OUTSIDE_VALIDITY_WINDOW);
        assertRejected(promotion, START.minusNanos(1), cart, OUTSIDE_VALIDITY_WINDOW);
    }

    @Test
    void buyXGetYRequiresBothTargetsAndDistinctUnits() {
        Promotion promotion = promotion(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE,
                new PromotionConfiguration.BuyXGetY(1, 1, true, List.of(product("buy")), List.of(product("get"))));
        assertTrue(evaluate(promotion, NOW,
                cart(item("buy", "c1", 1, 100), item("get", "c2", 1, 200))).eligible());
        assertRejected(promotion, NOW,
                cart(item("buy", "c1", 1, 100)), BUY_GET_QUANTITY_NOT_MET);

        Promotion overlapping = promotion(PromotionType.BUY_X_GET_Y_CHEAPEST_FREE,
                new PromotionConfiguration.BuyXGetY(1, 1, true, List.of(product("p1")), List.of(product("p1"))));
        assertRejected(overlapping, NOW,
                cart(item("p1", "c1", 1, 100)), BUY_GET_QUANTITY_NOT_MET);
        assertTrue(evaluate(overlapping, NOW, cart(item("p1", "c1", 2, 100))).eligible());
    }

    @Test
    void bundleChecksEveryComponentWithoutReusingUnits() {
        Promotion bundle = promotion(PromotionType.BUNDLE_PRICING,
                new PromotionConfiguration.BundlePricing(List.of(
                        new PromotionConfiguration.BundleComponent(product("p1"), 1),
                        new PromotionConfiguration.BundleComponent(category("c1"), 1)), 250));
        assertTrue(evaluate(bundle, NOW,
                cart(item("p1", "c1", 1, 100), item("p2", "c1", 1, 200))).eligible());
        assertRejected(bundle, NOW, cart(item("p1", "c1", 1, 100)), BUNDLE_COMPONENTS_NOT_MET);
    }

    @Test
    void orderThresholdIncludesExactBoundary() {
        Promotion threshold = promotion(PromotionType.ORDER_LEVEL_THRESHOLD,
                new PromotionConfiguration.OrderThreshold(500, new PromotionConfiguration.FixedAmount(100)));

        assertTrue(evaluate(threshold, NOW, cart(item("p1", "c1", 1, 500))).eligible());
        assertRejected(threshold, NOW, cart(item("p1", "c1", 1, 499)), ORDER_THRESHOLD_NOT_MET);
    }

    @Test
    void nthVisitUsesPendingSaleAsNextVisitAndRequiresExactVisit() {
        Promotion nth = promotion(PromotionType.NTH_VISIT_IN_MONTH,
                new PromotionConfiguration.NthVisitInMonth(3, new PromotionConfiguration.PercentageAmount(1000)));
        Cart cart = cart(item("p1", "c1", 1, 100));

        assertTrue(evaluate(nth, NOW, cart, 2, Map.of()).eligible());
        assertRejected(nth, NOW, cart, 3, Map.of(), VISIT_COUNT_NOT_MET);
        assertRejectedWithoutCustomer(nth, NOW, cart, 2, Map.of(), CUSTOMER_REQUIRED);
    }

    @Test
    void rollingThirtyDayBoundaryIsExclusive() {
        UUID id = UUID.randomUUID();
        Promotion once = promotion(id, PromotionType.FIXED_DISCOUNT,
                new PromotionConfiguration.FixedDiscount(List.of(product("p1")), 50), true);
        Cart cart = cart(item("p1", "c1", 1, 100));
        Instant cutoff = NOW.minusSeconds(30L * 24 * 60 * 60);

        assertTrue(evaluate(once, NOW, cart, 0, Map.of(id, cutoff)).eligible());
        assertRejected(once, NOW, cart, 0, Map.of(id, cutoff.plusNanos(1)), RECENT_REDEMPTION_LIMIT);
        assertRejectedWithoutCustomer(once, NOW, cart, 0, Map.of(), CUSTOMER_REQUIRED);
    }

    @Test
    void invalidPromotionConfigurationThrowsInsteadOfBecomingIneligible() {
        assertThrows(IllegalArgumentException.class, () -> new Promotion(
                UUID.randomUUID(), PromotionType.FIXED_DISCOUNT, 1, Optional.empty(), START, END, false,
                new PromotionConfiguration.PercentageDiscount(List.of(product("p1")), 1000)));
        assertThrows(IllegalArgumentException.class,
                () -> new PromotionConfiguration.BuyXGetY(0, 1, false, List.of(product("p1")), List.of(product("p2"))));
    }

    @Test
    void arithmeticOverflowIsNotReportedAsNormalIneligibility() {
        Promotion threshold = promotion(PromotionType.ORDER_LEVEL_THRESHOLD,
                new PromotionConfiguration.OrderThreshold(Long.MAX_VALUE, new PromotionConfiguration.FixedAmount(1)));
        Cart overflowingCart = cart(
                item("p1", "c1", 1, Long.MAX_VALUE), item("p2", "c2", 1, 1));

        assertThrows(ArithmeticException.class, () -> evaluator.evaluate(threshold, overflowingCart, context(NOW, 0, Map.of())));
    }

    private PromotionEligibility evaluate(Promotion promotion, Instant time, Cart cart) {
        return evaluator.evaluate(promotion, cart, context(time, 0, Map.of()));
    }

    private PromotionEligibility evaluate(Promotion promotion, Instant time, Cart cart, int visits, Map<UUID, Instant> redemptions) {
        return evaluator.evaluate(promotion, cart, context(time, visits, redemptions));
    }

    private void assertRejected(Promotion promotion, Instant time, Cart cart,
                                PromotionEligibility.RejectionReason reason) {
        assertRejection(promotion, cart, context(time, 0, Map.of()), reason);
    }

    private void assertRejected(Promotion promotion, Instant time, Cart cart, int visits,
                               Map<UUID, Instant> redemptions,
                               PromotionEligibility.RejectionReason reason) {
        assertRejection(promotion, cart, context(time, visits, redemptions), reason);
    }

    private void assertRejectedWithoutCustomer(Promotion promotion, Instant time, Cart cart, int visits,
                                               Map<UUID, Instant> redemptions,
                                               PromotionEligibility.RejectionReason reason) {
        assertRejection(promotion, cart, context(Optional.empty(), time, visits, redemptions), reason);
    }

    private void assertRejection(Promotion promotion, Cart cart, PricingContext context,
                                 PromotionEligibility.RejectionReason reason) {
        PromotionEligibility result = evaluator.evaluate(promotion, cart, context);
        assertFalse(result.eligible());
        assertEquals(Set.of(reason), result.rejectionReasons());
    }

    private static PricingContext context(Instant time, int visits, Map<UUID, Instant> redemptions) {
        return context(Optional.of("customer-1"), time, visits, redemptions);
    }

    private static PricingContext context(Optional<String> customerId, Instant time, int visits,
                                          Map<UUID, Instant> redemptions) {
        return new PricingContext(customerId, time, visits, redemptions);
    }

    private static Promotion promotion(PromotionType type, PromotionConfiguration configuration) {
        return promotion(UUID.randomUUID(), type, configuration, false);
    }

    private static Promotion promotion(UUID id, PromotionType type,
                                       PromotionConfiguration configuration, boolean oncePer30Days) {
        return new Promotion(id, type, 1, Optional.empty(), START, END, oncePer30Days, configuration);
    }

    private static PromotionConfiguration.Target product(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, id);
    }

    private static PromotionConfiguration.Target category(String id) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.CATEGORY, id);
    }

    private static Cart cart(CartItem... items) {
        return new Cart("USD", List.of(items));
    }

    private static CartItem item(String productId, String categoryId, int quantity, long priceMinor) {
        return new CartItem("line-" + productId + "-" + categoryId,
                productId, Optional.of(categoryId), quantity, priceMinor);
    }
}
