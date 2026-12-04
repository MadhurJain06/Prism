package com.prism.pricing.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** Immutable total and allocation for one validated promotion combination. */
public record PromotionCombinationResult(
        long originalTotalMinor,
        long totalDiscountMinor,
        long finalTotalMinor,
        Map<String, Long> lineDiscountAllocationsMinor,
        long orderLevelDiscountMinor,
        List<PromotionApplication> selectedPromotionApplications,
        List<RejectedPair> rejectedPairs,
        Status status) {

    public enum Status { ACCEPTED, REJECTED }
    public enum RejectionReason {
        INCOMPATIBLE,
        UNRESOLVED_COMPATIBILITY,
        MISSING_COMPATIBILITY_RESULT,
        MISSING_COMPOSITION_DECISION
    }

    public record RejectedPair(UUID firstPromotionId, UUID secondPromotionId, RejectionReason reason) {
        public RejectedPair {
            Objects.requireNonNull(firstPromotionId, "firstPromotionId");
            Objects.requireNonNull(secondPromotionId, "secondPromotionId");
            Objects.requireNonNull(reason, "reason");
            if (firstPromotionId.compareTo(secondPromotionId) > 0) {
                UUID swap = firstPromotionId;
                firstPromotionId = secondPromotionId;
                secondPromotionId = swap;
            }
        }
    }

    public PromotionCombinationResult {
        if (originalTotalMinor < 0 || totalDiscountMinor < 0 || finalTotalMinor < 0
                || orderLevelDiscountMinor < 0) {
            throw new IllegalArgumentException("combination totals must be nonnegative");
        }
        if (totalDiscountMinor > originalTotalMinor
                || Math.subtractExact(originalTotalMinor, totalDiscountMinor) != finalTotalMinor) {
            throw new IllegalArgumentException("final total must equal original total minus discounts");
        }
        Objects.requireNonNull(lineDiscountAllocationsMinor, "lineDiscountAllocationsMinor");
        TreeMap<String, Long> allocations = new TreeMap<>();
        lineDiscountAllocationsMinor.forEach((lineId, amount) -> {
            if (lineId == null || lineId.isBlank() || amount == null || amount < 0) {
                throw new IllegalArgumentException("line allocations need nonblank IDs and nonnegative amounts");
            }
            allocations.put(lineId, amount);
        });
        long allocatedTotal = orderLevelDiscountMinor;
        for (long amount : allocations.values()) allocatedTotal = Math.addExact(allocatedTotal, amount);
        if (allocatedTotal != totalDiscountMinor) {
            throw new IllegalArgumentException("line and order discounts must sum to totalDiscountMinor");
        }
        lineDiscountAllocationsMinor = Collections.unmodifiableMap(allocations);

        Objects.requireNonNull(selectedPromotionApplications, "selectedPromotionApplications");
        ArrayList<PromotionApplication> selected = new ArrayList<>(selectedPromotionApplications);
        selected.sort(Comparator.comparing(PromotionApplication::promotionId));
        if (new HashSet<>(selected.stream().map(PromotionApplication::promotionId).toList()).size() != selected.size()) {
            throw new IllegalArgumentException("selected promotions must be unique");
        }
        selectedPromotionApplications = List.copyOf(selected);

        Objects.requireNonNull(rejectedPairs, "rejectedPairs");
        ArrayList<RejectedPair> rejected = new ArrayList<>(rejectedPairs);
        rejected.sort(Comparator.comparing(RejectedPair::firstPromotionId)
                .thenComparing(RejectedPair::secondPromotionId).thenComparing(RejectedPair::reason));
        rejectedPairs = List.copyOf(rejected);
        Objects.requireNonNull(status, "status");
        if (status == Status.ACCEPTED && !rejectedPairs.isEmpty()) {
            throw new IllegalArgumentException("accepted combinations cannot contain rejected pairs");
        }
        if (status == Status.REJECTED && (rejectedPairs.isEmpty() || !selectedPromotionApplications.isEmpty()
                || totalDiscountMinor != 0)) {
            throw new IllegalArgumentException("rejected combinations need reasons and cannot select discounts");
        }
    }
}
