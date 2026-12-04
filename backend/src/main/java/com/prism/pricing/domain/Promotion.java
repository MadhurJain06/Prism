package com.prism.pricing.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record Promotion(
        UUID id,
        PromotionType type,
        int priority,
        Optional<String> exclusivityGroup,
        Instant validFrom,
        Instant validUntil,
        boolean oncePerCustomerPer30Days,
        PromotionConfiguration configuration) {

    public Promotion {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(exclusivityGroup, "exclusivityGroup");
        exclusivityGroup = exclusivityGroup.map(group -> {
            if (group.isBlank()) {
                throw new IllegalArgumentException("exclusivityGroup must not be blank");
            }
            return group;
        });
        Objects.requireNonNull(validFrom, "validFrom");
        Objects.requireNonNull(validUntil, "validUntil");
        if (!validFrom.isBefore(validUntil)) {
            throw new IllegalArgumentException("validFrom must be before validUntil");
        }
        Objects.requireNonNull(configuration, "configuration");
        if (!configurationMatchesType(type, configuration)) {
            throw new IllegalArgumentException("configuration does not match promotion type");
        }
    }

    private static boolean configurationMatchesType(PromotionType type, PromotionConfiguration configuration) {
        return switch (type) {
            case PERCENTAGE_DISCOUNT -> configuration instanceof PromotionConfiguration.PercentageDiscount;
            case FIXED_DISCOUNT -> configuration instanceof PromotionConfiguration.FixedDiscount;
            case BUY_X_GET_Y_CHEAPEST_FREE -> configuration instanceof PromotionConfiguration.BuyXGetY;
            case BUNDLE_PRICING -> configuration instanceof PromotionConfiguration.BundlePricing;
            case ORDER_LEVEL_THRESHOLD -> configuration instanceof PromotionConfiguration.OrderThreshold;
            case NTH_VISIT_IN_MONTH -> configuration instanceof PromotionConfiguration.NthVisitInMonth;
        };
    }
}
