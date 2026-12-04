package com.prism.pricing.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

public record PricingContext(
        Optional<String> customerId,
        Instant evaluatedAt,
        int completedVisitsInMonth,
        Map<UUID, Instant> lastRedemptionAtByPromotion) {

    public PricingContext {
        Objects.requireNonNull(customerId, "customerId");
        customerId.ifPresent(customer -> {
            if (customer.isBlank()) {
                throw new IllegalArgumentException("customerId must not be blank");
            }
        });
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");
        if (completedVisitsInMonth < 0) {
            throw new IllegalArgumentException("completedVisitsInMonth must be nonnegative");
        }
        Objects.requireNonNull(lastRedemptionAtByPromotion, "lastRedemptionAtByPromotion");
        TreeMap<UUID, Instant> redemptions = new TreeMap<>();
        lastRedemptionAtByPromotion.forEach((promotionId, redeemedAt) -> {
            Objects.requireNonNull(promotionId, "redemption promotionId");
            Objects.requireNonNull(redeemedAt, "redemption timestamp");
            if (redeemedAt.isAfter(evaluatedAt)) {
                throw new IllegalArgumentException("redemption timestamps cannot be after evaluatedAt");
            }
            redemptions.put(promotionId, redeemedAt);
        });
        lastRedemptionAtByPromotion = Collections.unmodifiableMap(redemptions);
    }
}
