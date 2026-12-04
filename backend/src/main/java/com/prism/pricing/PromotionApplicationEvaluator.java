package com.prism.pricing;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionApplication;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionEligibility;
import com.prism.pricing.domain.PromotionType;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Calculates one promotion's application after eligibility has been established. */
public final class PromotionApplicationEvaluator {

    private static final BigInteger BASIS_POINT_DENOMINATOR = BigInteger.valueOf(10_000);
    private static final Comparator<PromotionConfiguration.BundleComponent> BUNDLE_ORDER =
            Comparator.comparing((PromotionConfiguration.BundleComponent c) ->
                            c.target().type() == PromotionConfiguration.TargetType.CATEGORY)
                    .thenComparing(c -> c.target().id());

    public PromotionApplication apply(
            Promotion promotion, Cart cart, PromotionEligibility eligibility) {
        Objects.requireNonNull(promotion, "promotion");
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(eligibility, "eligibility");
        if (!eligibility.eligible() || !promotion.id().equals(eligibility.promotionId())) {
            throw new IllegalArgumentException("eligibility must be eligible for this promotion");
        }
        long cartTotal = cart.originalTotalMinor();

        return switch (promotion.type()) {
            case PERCENTAGE_DISCOUNT -> {
                var config = requireConfig(promotion, PromotionConfiguration.PercentageDiscount.class);
                yield percentage(promotion, cart, config.targets(), config.basisPoints());
            }
            case FIXED_DISCOUNT -> fixed(promotion, cart,
                    requireConfig(promotion, PromotionConfiguration.FixedDiscount.class));
            case BUY_X_GET_Y_CHEAPEST_FREE -> buyXGetY(promotion, cart,
                    requireConfig(promotion, PromotionConfiguration.BuyXGetY.class));
            case BUNDLE_PRICING -> bundle(promotion, cart,
                    requireConfig(promotion, PromotionConfiguration.BundlePricing.class));
            case ORDER_LEVEL_THRESHOLD -> orderLevel(promotion, cartTotal,
                    requireConfig(promotion, PromotionConfiguration.OrderThreshold.class).discount());
            case NTH_VISIT_IN_MONTH -> orderLevel(promotion, cartTotal,
                    requireConfig(promotion, PromotionConfiguration.NthVisitInMonth.class).discount());
        };
    }

    private static PromotionApplication percentage(
            Promotion promotion, Cart cart, List<PromotionConfiguration.Target> targets, int basisPoints) {
        Map<String, Long> allocations = new LinkedHashMap<>();
        long total = 0;
        for (CartItem item : cart.items()) {
            if (matchesAny(targets, item)) {
                long discount = percentageOf(item.lineTotalMinor(), basisPoints);
                allocations.put(item.lineId(), discount);
                total = Math.addExact(total, discount);
            }
        }
        return lineResult(promotion, allocations, total);
    }

    private static PromotionApplication fixed(
            Promotion promotion, Cart cart, PromotionConfiguration.FixedDiscount config) {
        Map<String, Long> allocations = new LinkedHashMap<>();
        long total = 0;
        for (CartItem item : cart.items()) {
            if (matchesAny(config.targets(), item)) {
                long perUnit = Math.min(config.amountMinor(), item.unitPriceMinor());
                long discount = Math.multiplyExact(perUnit, item.quantity());
                allocations.put(item.lineId(), discount);
                total = Math.addExact(total, discount);
            }
        }
        return lineResult(promotion, allocations, total);
    }

    private static PromotionApplication buyXGetY(
            Promotion promotion, Cart cart, PromotionConfiguration.BuyXGetY config) {
        long qualifying = matchingQuantity(config.qualifyingTargets(), cart);
        long reward = matchingQuantity(config.rewardTargets(), cart);
        long overlap = 0;
        for (CartItem item : cart.items()) {
            if (matchesAny(config.qualifyingTargets(), item) && matchesAny(config.rewardTargets(), item)) {
                overlap = Math.addExact(overlap, item.quantity());
            }
        }
        long union = Math.addExact(qualifying, Math.subtractExact(reward, overlap));
        long completeApplications = Math.min(qualifying / config.buyQuantity(), reward / config.getQuantity());
        completeApplications = Math.min(completeApplications,
                union / Math.addExact((long) config.buyQuantity(), config.getQuantity()));
        if (!config.repeatable()) {
            completeApplications = Math.min(1, completeApplications);
        }
        if (completeApplications == 0) {
            throw new IllegalArgumentException("eligible promotion has no disjoint buy/reward application");
        }
        long requiredBuy = Math.multiplyExact(completeApplications, config.buyQuantity());
        long rewardUnits = Math.multiplyExact(completeApplications, config.getQuantity());
        long overlapRewardLimit = Math.max(0, qualifying - requiredBuy);

        List<CartItem> candidates = cart.items().stream()
                .filter(item -> matchesAny(config.rewardTargets(), item))
                .sorted(Comparator.comparingLong(CartItem::unitPriceMinor).thenComparing(CartItem::lineId))
                .toList();
        Map<String, Long> allocations = new LinkedHashMap<>();
        List<String> affected = new ArrayList<>();
        long remainingRewards = rewardUnits;
        long remainingOverlapAllowance = overlapRewardLimit;
        for (CartItem item : candidates) {
            boolean canBuy = matchesAny(config.qualifyingTargets(), item);
            long available = Math.min(item.quantity(), remainingRewards);
            if (canBuy) {
                available = Math.min(available, remainingOverlapAllowance);
            }
            if (available == 0) {
                continue;
            }
            long discount = Math.multiplyExact(item.unitPriceMinor(), available);
            allocations.put(item.lineId(), discount);
            affected.add(item.lineId());
            remainingRewards -= available;
            if (canBuy) {
                remainingOverlapAllowance -= available;
            }
            if (remainingRewards == 0) {
                break;
            }
        }
        if (remainingRewards != 0) {
            throw new IllegalArgumentException("eligibility result does not provide enough distinct reward units");
        }
        return lineResult(promotion, affected, allocations, sum(allocations));
    }

    private static PromotionApplication bundle(
            Promotion promotion, Cart cart, PromotionConfiguration.BundlePricing config) {
        List<PromotionConfiguration.BundleComponent> components = config.components().stream()
                .sorted(BUNDLE_ORDER).toList();
        List<CartItem> items = cart.items().stream().sorted(Comparator.comparing(CartItem::lineId)).toList();
        Map<String, Long> remaining = new HashMap<>();
        for (CartItem item : items) remaining.put(item.lineId(), (long) item.quantity());
        Map<String, Long> totalAllocations = new HashMap<>();
        boolean applied = false;
        while (true) {
            Map<String, Long> used = new LinkedHashMap<>();
            Map<String, Long> instanceRemaining = new HashMap<>(remaining);
            boolean complete = true;
            for (PromotionConfiguration.BundleComponent component : components) {
                long need = component.quantity();
                for (CartItem item : items) {
                    long available = instanceRemaining.get(item.lineId());
                    if (available == 0 || !matchesAny(List.of(component.target()), item)) {
                        continue;
                    }
                    long take = Math.min(available, need);
                    instanceRemaining.put(item.lineId(), available - take);
                    used.merge(item.lineId(), take, Math::addExact);
                    need -= take;
                    if (need == 0) break;
                }
                if (need != 0) {
                    complete = false;
                    break;
                }
            }
            if (!complete) break;
            applied = true;
            remaining = instanceRemaining;
            long originalBundleValue = 0;
            Map<String, Long> grossByLine = new HashMap<>();
            for (Map.Entry<String, Long> entry : used.entrySet()) {
                long gross = Math.multiplyExact(entry.getValue(), unitPrice(items, entry.getKey()));
                grossByLine.put(entry.getKey(), gross);
                originalBundleValue = Math.addExact(originalBundleValue, gross);
            }
            long discount = Math.max(0, Math.subtractExact(originalBundleValue,
                    Math.min(originalBundleValue, config.bundlePriceMinor())));
            if (discount > 0) {
                allocateProportionally(discount, grossByLine, totalAllocations);
            }
        }
        if (!applied) {
            throw new IllegalArgumentException("eligible promotion has no available bundle instance");
        }
        return lineResult(promotion, totalAllocations, sum(totalAllocations));
    }

    private static PromotionApplication orderLevel(
            Promotion promotion, long cartTotal, PromotionConfiguration.DiscountAmount amount) {
        long discount;
        if (amount instanceof PromotionConfiguration.PercentageAmount percentage) {
            discount = percentageOf(cartTotal, percentage.basisPoints());
        } else {
            discount = Math.min(cartTotal, ((PromotionConfiguration.FixedAmount) amount).amountMinor());
        }
        return new PromotionApplication(promotion.id(), discount, List.of(), Map.of(), discount);
    }

    private static void allocateProportionally(
            long discount, Map<String, Long> grossByLine, Map<String, Long> aggregate) {
        long grossTotal = sum(grossByLine);
        record Remainder(String lineId, BigInteger remainder) { }
        List<Remainder> remainders = new ArrayList<>();
        long assigned = 0;
        for (Map.Entry<String, Long> entry : grossByLine.entrySet()) {
            BigInteger[] share = BigInteger.valueOf(discount).multiply(BigInteger.valueOf(entry.getValue()))
                    .divideAndRemainder(BigInteger.valueOf(grossTotal));
            long floor = share[0].longValueExact();
            aggregate.merge(entry.getKey(), floor, Math::addExact);
            assigned = Math.addExact(assigned, floor);
            remainders.add(new Remainder(entry.getKey(), share[1]));
        }
        remainders.sort(Comparator.comparing(Remainder::remainder).reversed().thenComparing(Remainder::lineId));
        long left = discount - assigned;
        for (int i = 0; i < left; i++) {
            aggregate.merge(remainders.get(i).lineId(), 1L, Math::addExact);
        }
    }

    private static PromotionApplication lineResult(
            Promotion promotion, Map<String, Long> allocations, long total) {
        return lineResult(promotion, new ArrayList<>(allocations.keySet()), allocations, total);
    }

    private static PromotionApplication lineResult(
            Promotion promotion, List<String> affected, Map<String, Long> allocations, long total) {
        return new PromotionApplication(promotion.id(), total, affected, allocations, 0);
    }

    private static long percentageOf(long amount, int basisPoints) {
        return BigInteger.valueOf(amount).multiply(BigInteger.valueOf(basisPoints))
                .divide(BASIS_POINT_DENOMINATOR).longValueExact();
    }

    private static long matchingQuantity(List<PromotionConfiguration.Target> targets, Cart cart) {
        long quantity = 0;
        for (CartItem item : cart.items()) {
            if (matchesAny(targets, item)) quantity = Math.addExact(quantity, item.quantity());
        }
        return quantity;
    }

    private static boolean matchesAny(List<PromotionConfiguration.Target> targets, CartItem item) {
        return targets.stream().anyMatch(target -> switch (target.type()) {
            case PRODUCT -> target.id().equals(item.productId());
            case CATEGORY -> item.categoryId().filter(target.id()::equals).isPresent();
        });
    }

    private static long unitPrice(List<CartItem> items, String lineId) {
        return items.stream().filter(item -> item.lineId().equals(lineId)).findFirst().orElseThrow().unitPriceMinor();
    }

    private static long sum(Map<String, Long> values) {
        long total = 0;
        for (long value : values.values()) total = Math.addExact(total, value);
        return total;
    }

    private static <T extends PromotionConfiguration> T requireConfig(Promotion promotion, Class<T> type) {
        if (!type.isInstance(promotion.configuration())) {
            throw new IllegalArgumentException("configuration does not match promotion type");
        }
        return type.cast(promotion.configuration());
    }
}
