package com.prism.pricing.domain;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionTest {

    @Test
    void requiresValidWindowAndMatchingConfiguration() {
        var config = new PromotionConfiguration.PercentageDiscount(
                List.of(new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, "p1")), 1500);
        assertThrows(IllegalArgumentException.class, () -> new Promotion(
                UUID.randomUUID(), PromotionType.PERCENTAGE_DISCOUNT, 1, Optional.empty(),
                Instant.parse("2026-02-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"), false, config));
        assertThrows(IllegalArgumentException.class, () -> new Promotion(
                UUID.randomUUID(), PromotionType.FIXED_DISCOUNT, 1, Optional.empty(),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"), false, config));
    }

    @Test
    void rejectsInvalidDiscountConfiguration() {
        var target = new PromotionConfiguration.Target(PromotionConfiguration.TargetType.CATEGORY, "cat");
        assertThrows(IllegalArgumentException.class,
                () -> new PromotionConfiguration.PercentageDiscount(List.of(target), 10_001));
        assertThrows(IllegalArgumentException.class,
                () -> new PromotionConfiguration.FixedDiscount(List.of(target), 0));
    }
}
