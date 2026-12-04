package com.prism.pricing;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.OrderLevelDiscountAllocation;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/** Proportionally allocates an order discount by original line value using integer minor units. */
public final class OrderLevelDiscountAllocator {

    public OrderLevelDiscountAllocation allocate(
            Cart cart, Map<String, Long> existingLineDiscountsMinor, long orderLevelDiscountMinor) {
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(existingLineDiscountsMinor, "existingLineDiscountsMinor");
        if (orderLevelDiscountMinor < 0) {
            throw new IllegalArgumentException("orderLevelDiscountMinor must be nonnegative");
        }
        long originalCartTotal = cart.originalTotalMinor();
        Map<String, CartItem> itemsById = new HashMap<>();
        Map<String, Long> existing = new HashMap<>();
        for (CartItem item : cart.items()) itemsById.put(item.lineId(), item);
        existingLineDiscountsMinor.forEach((lineId, amount) -> {
            if (lineId == null || amount == null || amount < 0) {
                throw new IllegalArgumentException("existing line discounts must have IDs and be nonnegative");
            }
            CartItem item = itemsById.get(lineId);
            if (item == null) throw new IllegalArgumentException("existing discount references an unknown cart line");
            if (amount > item.lineTotalMinor()) {
                throw new IllegalArgumentException("existing line discount exceeds original line value");
            }
            existing.put(lineId, amount);
        });

        List<Share> active = new ArrayList<>();
        long totalCapacity = 0;
        for (CartItem item : cart.items().stream().sorted(Comparator.comparing(CartItem::lineId)).toList()) {
            long weight = item.lineTotalMinor();
            if (weight == 0) continue;
            long capacity = Math.subtractExact(weight, existing.getOrDefault(item.lineId(), 0L));
            totalCapacity = Math.addExact(totalCapacity, capacity);
            if (capacity > 0) active.add(new Share(item.lineId(), weight, capacity));
        }
        if (orderLevelDiscountMinor > totalCapacity || orderLevelDiscountMinor > originalCartTotal) {
            throw new IllegalArgumentException("order discount exceeds remaining cart discount capacity");
        }
        if (orderLevelDiscountMinor == 0) {
            return new OrderLevelDiscountAllocation(0, Map.of());
        }

        Map<String, Long> allocations = new TreeMap<>();
        long remaining = orderLevelDiscountMinor;
        while (remaining > 0) {
            BigInteger totalWeight = active.stream().map(share -> BigInteger.valueOf(share.weight()))
                    .reduce(BigInteger.ZERO, BigInteger::add);
            Set<String> saturated = new HashSet<>();
            for (Share share : active) {
                BigInteger idealNumerator = BigInteger.valueOf(remaining).multiply(BigInteger.valueOf(share.weight()));
                BigInteger capacityNumerator = BigInteger.valueOf(share.capacity()).multiply(totalWeight);
                if (idealNumerator.compareTo(capacityNumerator) > 0) saturated.add(share.lineId());
            }

            if (!saturated.isEmpty()) {
                long saturatedTotal = 0;
                for (Share share : active) {
                    if (saturated.contains(share.lineId())) {
                        allocations.put(share.lineId(), share.capacity());
                        saturatedTotal = Math.addExact(saturatedTotal, share.capacity());
                    }
                }
                remaining = Math.subtractExact(remaining, saturatedTotal);
                active.removeIf(share -> saturated.contains(share.lineId()));
                continue;
            }

            record Remainder(String lineId, BigInteger remainder) { }
            List<Remainder> remainders = new ArrayList<>();
            long assigned = 0;
            for (Share share : active) {
                BigInteger[] divided = BigInteger.valueOf(remaining).multiply(BigInteger.valueOf(share.weight()))
                        .divideAndRemainder(totalWeight);
                long floor = divided[0].longValueExact();
                if (floor > share.capacity()) {
                    throw new IllegalStateException("proportional floor exceeded an unsaturated line capacity");
                }
                allocations.put(share.lineId(), floor);
                assigned = Math.addExact(assigned, floor);
                remainders.add(new Remainder(share.lineId(), divided[1]));
            }
            int remainingMinorUnits = Math.toIntExact(Math.subtractExact(remaining, assigned));
            remainders.sort(Comparator.comparing(Remainder::remainder).reversed().thenComparing(Remainder::lineId));
            for (int i = 0; i < remainingMinorUnits; i++) {
                Remainder remainder = remainders.get(i);
                long current = allocations.get(remainder.lineId());
                Share share = active.stream().filter(s -> s.lineId().equals(remainder.lineId())).findFirst().orElseThrow();
                if (current >= share.capacity()) {
                    throw new IllegalStateException("largest-remainder unit exceeded line capacity");
                }
                allocations.put(remainder.lineId(), Math.addExact(current, 1));
            }
            remaining = 0;
        }
        allocations.values().removeIf(amount -> amount == 0);
        return new OrderLevelDiscountAllocation(orderLevelDiscountMinor, allocations);
    }

    private record Share(String lineId, long weight, long capacity) { }
}
