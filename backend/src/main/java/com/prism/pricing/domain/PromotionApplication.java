package com.prism.pricing.domain;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** The result of applying one already-eligible promotion to a cart. */
public record PromotionApplication(
        UUID promotionId,
        long totalDiscountMinor,
        List<String> affectedLineIds,
        Map<String, Long> lineDiscountAllocationsMinor,
        long orderLevelDiscountMinor) {

    public PromotionApplication {
        Objects.requireNonNull(promotionId, "promotionId");
        if (totalDiscountMinor < 0 || orderLevelDiscountMinor < 0) {
            throw new IllegalArgumentException("discounts must be nonnegative");
        }
        Objects.requireNonNull(affectedLineIds, "affectedLineIds");
        affectedLineIds = List.copyOf(affectedLineIds);
        if (new HashSet<>(affectedLineIds).size() != affectedLineIds.size()) {
            throw new IllegalArgumentException("affectedLineIds must be unique");
        }
        Objects.requireNonNull(lineDiscountAllocationsMinor, "lineDiscountAllocationsMinor");
        TreeMap<String, Long> allocations = new TreeMap<>();
        lineDiscountAllocationsMinor.forEach((lineId, amount) -> {
            if (lineId == null || lineId.isBlank() || amount == null || amount < 0) {
                throw new IllegalArgumentException("line allocations need nonblank IDs and nonnegative amounts");
            }
            allocations.put(lineId, amount);
        });
        if (!affectedLineIds.containsAll(allocations.keySet())) {
            throw new IllegalArgumentException("allocated lines must be affected lines");
        }
        long total = orderLevelDiscountMinor;
        for (long amount : allocations.values()) {
            total = Math.addExact(total, amount);
        }
        if (total != totalDiscountMinor) {
            throw new IllegalArgumentException("line and order allocations must sum to totalDiscountMinor");
        }
        lineDiscountAllocationsMinor = Collections.unmodifiableMap(allocations);
    }
}
