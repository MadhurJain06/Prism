package com.prism.pricing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PricingResultTest {

    @Test
    void validatesIntegerTotalsAndAllocation() {
        var promotion = new Promotion(
                UUID.randomUUID(), PromotionType.FIXED_DISCOUNT, 1, Optional.empty(),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"), false,
                new PromotionConfiguration.FixedDiscount(
                        List.of(new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, "p1")), 125));
        var applied = new AppliedPromotion(promotion, "apply-1", List.of("line-1"), 125,
                Map.of("line-1", 125L), "Fixed discount");
        var result = new PricingResult("USD", 1000, 125, 875, List.of(applied), List.of(), "rules-3", "engine-1");

        assertEquals(875, result.finalTotalMinor());
        assertThrows(IllegalArgumentException.class,
                () -> new AppliedPromotion(promotion, "apply-2", List.of("line-1"), 125,
                        Map.of("line-1", 124L), "Allocation mismatch"));
        assertThrows(IllegalArgumentException.class,
                () -> new PricingResult("USD", 1000, 125, 874, List.of(applied), List.of(), "rules-3", "engine-1"));
    }

    @Test
    void requiresReasonsForIneligiblePromotions() {
        assertThrows(IllegalArgumentException.class,
                () -> PromotionEligibility.ineligible(UUID.randomUUID(), Set.of()));
        assertEquals(true, PromotionEligibility.eligible(UUID.randomUUID()).eligible());
    }
}
