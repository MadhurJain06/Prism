package com.prism.pricing.domain;

import java.util.Objects;
import java.util.Optional;

public record CartItem(
        String lineId,
        String productId,
        Optional<String> categoryId,
        int quantity,
        long unitPriceMinor) {

    public CartItem {
        requireText(lineId, "lineId");
        requireText(productId, "productId");
        Objects.requireNonNull(categoryId, "categoryId");
        categoryId.ifPresent(category -> requireText(category, "categoryId"));
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (unitPriceMinor < 0) {
            throw new IllegalArgumentException("unitPriceMinor must be nonnegative");
        }
    }

    public long lineTotalMinor() {
        return Math.multiplyExact(unitPriceMinor, quantity);
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
