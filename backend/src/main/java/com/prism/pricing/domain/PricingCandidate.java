package com.prism.pricing.domain;

import java.util.Objects;

/** One eligible promotion and its precomputed single-promotion application. */
public record PricingCandidate(Promotion promotion, PromotionApplication application) {
    public PricingCandidate {
        Objects.requireNonNull(promotion, "promotion");
        Objects.requireNonNull(application, "application");
        if (!promotion.id().equals(application.promotionId())) {
            throw new IllegalArgumentException("application promotion ID must match candidate promotion ID");
        }
    }
}
