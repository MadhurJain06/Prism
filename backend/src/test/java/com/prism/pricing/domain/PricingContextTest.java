package com.prism.pricing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PricingContextTest {

    @Test
    void rejectsNegativeVisitCountAndCopiesEligibilityContext() {
        assertThrows(IllegalArgumentException.class, () -> new PricingContext(
                Optional.empty(), Instant.EPOCH, -1, Map.of()));

        UUID promotionId = UUID.randomUUID();
        Map<UUID, Instant> recentRedemptions = new HashMap<>(Map.of(promotionId, Instant.EPOCH));
        PricingContext context = new PricingContext(
                Optional.of("customer-1"), Instant.EPOCH, 2, recentRedemptions);
        recentRedemptions.clear();

        assertEquals(Map.of(promotionId, Instant.EPOCH), context.lastRedemptionAtByPromotion());
        assertThrows(UnsupportedOperationException.class,
                () -> context.lastRedemptionAtByPromotion().clear());
        assertThrows(IllegalArgumentException.class, () -> new PricingContext(
                Optional.of("customer-1"), Instant.EPOCH, 0, Map.of(promotionId, Instant.EPOCH.plusNanos(1))));
    }
}
