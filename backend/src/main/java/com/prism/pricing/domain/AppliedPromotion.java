package com.prism.pricing.domain;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public record AppliedPromotion(
        Promotion promotion,
        String applicationId,
        List<String> affectedLineIds,
        long discountMinor,
        Map<String, Long> lineDiscountAllocationsMinor,
        String explanation) {

    public AppliedPromotion {
        Objects.requireNonNull(promotion, "promotion");
        requireText(applicationId, "applicationId");
        Objects.requireNonNull(affectedLineIds, "affectedLineIds");
        affectedLineIds = List.copyOf(affectedLineIds);
        if (new HashSet<>(affectedLineIds).size() != affectedLineIds.size()) {
            throw new IllegalArgumentException("affectedLineIds must be unique");
        }
        if (discountMinor < 0) {
            throw new IllegalArgumentException("discountMinor must be nonnegative");
        }
        Objects.requireNonNull(lineDiscountAllocationsMinor, "lineDiscountAllocationsMinor");
        TreeMap<String, Long> allocations = new TreeMap<>();
        lineDiscountAllocationsMinor.forEach((lineId, amount) -> {
            requireText(lineId, "allocation lineId");
            Objects.requireNonNull(amount, "allocation amount");
            if (amount < 0) {
                throw new IllegalArgumentException("line allocations must be nonnegative");
            }
            allocations.put(lineId, amount);
        });
        if (!affectedLineIds.containsAll(allocations.keySet())) {
            throw new IllegalArgumentException("allocated lines must be affected lines");
        }
        long allocatedTotal = 0;
        for (long amount : allocations.values()) {
            allocatedTotal = Math.addExact(allocatedTotal, amount);
        }
        if (allocatedTotal != discountMinor) {
            throw new IllegalArgumentException("line allocations must sum to discountMinor");
        }
        lineDiscountAllocationsMinor = Collections.unmodifiableMap(allocations);
        requireText(explanation, "explanation");
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
