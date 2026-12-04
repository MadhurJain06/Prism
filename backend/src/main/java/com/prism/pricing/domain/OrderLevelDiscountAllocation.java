package com.prism.pricing.domain;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Order-level discount audit amount and its exact line allocation. */
public record OrderLevelDiscountAllocation(
        long orderLevelDiscountMinor,
        Map<String, Long> lineAllocationsMinor) {

    public OrderLevelDiscountAllocation {
        if (orderLevelDiscountMinor < 0) {
            throw new IllegalArgumentException("orderLevelDiscountMinor must be nonnegative");
        }
        Objects.requireNonNull(lineAllocationsMinor, "lineAllocationsMinor");
        TreeMap<String, Long> allocations = new TreeMap<>();
        lineAllocationsMinor.forEach((lineId, amount) -> {
            if (lineId == null || lineId.isBlank() || amount == null || amount < 0) {
                throw new IllegalArgumentException("allocations require nonblank line IDs and nonnegative amounts");
            }
            allocations.put(lineId, amount);
        });
        long allocated = 0;
        for (long amount : allocations.values()) allocated = Math.addExact(allocated, amount);
        if (allocated != orderLevelDiscountMinor) {
            throw new IllegalArgumentException("line allocations must sum to orderLevelDiscountMinor");
        }
        lineAllocationsMinor = Collections.unmodifiableMap(allocations);
    }
}
