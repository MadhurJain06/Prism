package com.prism.persistence.rule;

import com.prism.pricing.domain.Promotion;
import java.util.Objects;

public record RuleSetPromotion(String businessKey, String name, Promotion promotion) {
    public RuleSetPromotion {
        requireText(businessKey, "businessKey");
        requireText(name, "name");
        Objects.requireNonNull(promotion, "promotion");
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
    }
}
