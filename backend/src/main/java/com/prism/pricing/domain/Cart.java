package com.prism.pricing.domain;

import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

public record Cart(String currencyCode, List<CartItem> items) {

    public Cart {
        Objects.requireNonNull(currencyCode, "currencyCode");
        if (!currencyCode.equals(currencyCode.toUpperCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("currencyCode must be uppercase ISO 4217");
        }
        Currency.getInstance(currencyCode);
        Objects.requireNonNull(items, "items");
        items = List.copyOf(items);
        if (new HashSet<>(items.stream().map(CartItem::lineId).toList()).size() != items.size()) {
            throw new IllegalArgumentException("line IDs must be unique within a cart");
        }
    }

    public long originalTotalMinor() {
        long total = 0;
        for (CartItem item : items) {
            total = Math.addExact(total, item.lineTotalMinor());
        }
        return total;
    }
}
