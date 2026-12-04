package com.prism.pricing.domain;

import java.util.List;
import java.util.Objects;

public record PricingResult(
        String currencyCode,
        long originalTotalMinor,
        long discountMinor,
        long finalTotalMinor,
        List<AppliedPromotion> appliedPromotions,
        List<PromotionEligibility> rejectedPromotions,
        String ruleVersion,
        String evaluatorVersion) {

    public PricingResult {
        Objects.requireNonNull(currencyCode, "currencyCode");
        if (!currencyCode.equals(currencyCode.toUpperCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("currencyCode must be uppercase ISO 4217");
        }
        java.util.Currency.getInstance(currencyCode);
        if (originalTotalMinor < 0 || discountMinor < 0 || finalTotalMinor < 0) {
            throw new IllegalArgumentException("pricing totals must be nonnegative");
        }
        if (discountMinor > originalTotalMinor
                || Math.subtractExact(originalTotalMinor, discountMinor) != finalTotalMinor) {
            throw new IllegalArgumentException("finalTotalMinor must equal originalTotalMinor - discountMinor");
        }
        Objects.requireNonNull(appliedPromotions, "appliedPromotions");
        appliedPromotions = List.copyOf(appliedPromotions);
        Objects.requireNonNull(rejectedPromotions, "rejectedPromotions");
        rejectedPromotions = List.copyOf(rejectedPromotions);
        if (rejectedPromotions.stream().anyMatch(PromotionEligibility::eligible)) {
            throw new IllegalArgumentException("rejectedPromotions cannot contain eligible promotions");
        }
        long appliedTotal = 0;
        for (AppliedPromotion promotion : appliedPromotions) {
            appliedTotal = Math.addExact(appliedTotal, promotion.discountMinor());
        }
        if (appliedTotal != discountMinor) {
            throw new IllegalArgumentException("applied promotion discounts must sum to discountMinor");
        }
        requireText(ruleVersion, "ruleVersion");
        requireText(evaluatorVersion, "evaluatorVersion");
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
