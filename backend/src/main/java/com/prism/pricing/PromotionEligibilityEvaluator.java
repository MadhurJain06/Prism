package com.prism.pricing;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PricingContext;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionEligibility;
import com.prism.pricing.domain.PromotionType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Checks one promotion against a cart and context; it does not price or combine promotions. */
public final class PromotionEligibilityEvaluator {

    private static final Duration REDEMPTION_WINDOW = Duration.ofDays(30);

    public PromotionEligibility evaluate(Promotion promotion, Cart cart, PricingContext context) {
        Objects.requireNonNull(promotion, "promotion");
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(context, "context");

        EnumSet<PromotionEligibility.RejectionReason> reasons =
                EnumSet.noneOf(PromotionEligibility.RejectionReason.class);
        if (context.evaluatedAt().isBefore(promotion.validFrom())
                || !context.evaluatedAt().isBefore(promotion.validUntil())) {
            reasons.add(PromotionEligibility.RejectionReason.OUTSIDE_VALIDITY_WINDOW);
        }

        switch (promotion.type()) {
            case PERCENTAGE_DISCOUNT -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.PercentageDiscount.class);
                if (!hasTarget(config.targets(), cart)) {
                    reasons.add(PromotionEligibility.RejectionReason.CART_TARGET_NOT_PRESENT);
                }
            }
            case FIXED_DISCOUNT -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.FixedDiscount.class);
                if (!hasTarget(config.targets(), cart)) {
                    reasons.add(PromotionEligibility.RejectionReason.CART_TARGET_NOT_PRESENT);
                }
            }
            case BUY_X_GET_Y_CHEAPEST_FREE -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.BuyXGetY.class);
                long buy = matchingQuantity(config.qualifyingTargets(), cart);
                long get = matchingQuantity(config.rewardTargets(), cart);
                long union = matchingQuantity(
                        concat(config.qualifyingTargets(), config.rewardTargets()), cart);
                long required = (long) config.buyQuantity() + config.getQuantity();
                if (buy < config.buyQuantity() || get < config.getQuantity() || union < required) {
                    reasons.add(PromotionEligibility.RejectionReason.BUY_GET_QUANTITY_NOT_MET);
                }
            }
            case BUNDLE_PRICING -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.BundlePricing.class);
                if (!hasBundleComponents(config.components(), cart)) {
                    reasons.add(PromotionEligibility.RejectionReason.BUNDLE_COMPONENTS_NOT_MET);
                }
            }
            case ORDER_LEVEL_THRESHOLD -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.OrderThreshold.class);
                if (cart.originalTotalMinor() < config.minimumOrderValueMinor()) {
                    reasons.add(PromotionEligibility.RejectionReason.ORDER_THRESHOLD_NOT_MET);
                }
            }
            case NTH_VISIT_IN_MONTH -> {
                var config = requireConfiguration(promotion, PromotionConfiguration.NthVisitInMonth.class);
                if (context.customerId().isEmpty()) {
                    reasons.add(PromotionEligibility.RejectionReason.CUSTOMER_REQUIRED);
                } else if ((long) context.completedVisitsInMonth() + 1 != config.visitNumber()) {
                    reasons.add(PromotionEligibility.RejectionReason.VISIT_COUNT_NOT_MET);
                }
            }
        }

        if (promotion.oncePerCustomerPer30Days()) {
            if (context.customerId().isEmpty()) {
                reasons.add(PromotionEligibility.RejectionReason.CUSTOMER_REQUIRED);
            } else {
                var lastRedemption = context.lastRedemptionAtByPromotion().get(promotion.id());
                if (lastRedemption != null
                        && Duration.between(lastRedemption, context.evaluatedAt()).compareTo(REDEMPTION_WINDOW) < 0) {
                    reasons.add(PromotionEligibility.RejectionReason.RECENT_REDEMPTION_LIMIT);
                }
            }
        }

        if (reasons.isEmpty()) {
            return PromotionEligibility.eligible(promotion.id());
        }
        return PromotionEligibility.ineligible(promotion.id(), reasons);
    }

    private static <T extends PromotionConfiguration> T requireConfiguration(
            Promotion promotion, Class<T> expectedType) {
        if (!expectedType.isInstance(promotion.configuration())) {
            throw new IllegalArgumentException("configuration does not match promotion type");
        }
        return expectedType.cast(promotion.configuration());
    }

    private static boolean hasTarget(List<PromotionConfiguration.Target> targets, Cart cart) {
        return cart.items().stream().anyMatch(item -> matchesAny(targets, item));
    }

    private static long matchingQuantity(List<PromotionConfiguration.Target> targets, Cart cart) {
        long quantity = 0;
        for (CartItem item : cart.items()) {
            if (matchesAny(targets, item)) {
                quantity = Math.addExact(quantity, item.quantity());
            }
        }
        return quantity;
    }

    private static boolean matchesAny(List<PromotionConfiguration.Target> targets, CartItem item) {
        return targets.stream().anyMatch(target -> switch (target.type()) {
            case PRODUCT -> target.id().equals(item.productId());
            case CATEGORY -> item.categoryId().filter(target.id()::equals).isPresent();
        });
    }

    private static List<PromotionConfiguration.Target> concat(
            List<PromotionConfiguration.Target> first, List<PromotionConfiguration.Target> second) {
        ArrayList<PromotionConfiguration.Target> targets = new ArrayList<>(first);
        targets.addAll(second);
        return targets;
    }

    private static boolean hasBundleComponents(
            List<PromotionConfiguration.BundleComponent> components, Cart cart) {
        Comparator<PromotionConfiguration.BundleComponent> assignmentOrder =
                Comparator.comparing((PromotionConfiguration.BundleComponent component) ->
                                component.target().type() == PromotionConfiguration.TargetType.CATEGORY)
                        .thenComparing(component -> component.target().id());
        List<PromotionConfiguration.BundleComponent> ordered = components.stream()
                .sorted(assignmentOrder)
                .toList();
        List<CartItem> cartItems = cart.items().stream()
                .sorted(Comparator.comparing(CartItem::lineId))
                .toList();
        Map<String, Long> remainingByLine = new HashMap<>();
        for (CartItem item : cartItems) {
            remainingByLine.put(item.lineId(), (long) item.quantity());
        }

        for (PromotionConfiguration.BundleComponent component : ordered) {
            long remainingNeed = component.quantity();
            for (CartItem item : cartItems) {
                long available = remainingByLine.get(item.lineId());
                if (available == 0 || !matchesAny(List.of(component.target()), item)) {
                    continue;
                }
                long used = Math.min(available, remainingNeed);
                remainingByLine.put(item.lineId(), available - used);
                remainingNeed -= used;
                if (remainingNeed == 0) {
                    break;
                }
            }
            if (remainingNeed > 0) {
                return false;
            }
        }
        return true;
    }
}
