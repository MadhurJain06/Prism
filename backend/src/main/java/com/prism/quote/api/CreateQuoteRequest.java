package com.prism.quote.api;

import java.util.List;

public record CreateQuoteRequest(String currencyCode, String customerId, List<Line> items) {
    public record Line(String lineId, String productId, String categoryId, Integer quantity, Long unitPriceMinor) { }
}
