package com.prism.persistence.quote;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "quote_line")
public class QuoteLineEntity {
    @Id private UUID id;
    @Column(name = "quote_id", nullable = false) private UUID quoteId;
    @Column(name = "line_key", nullable = false) private String lineKey;
    @Column(name = "product_id") private String productId;
    @Column(name = "category_id") private String categoryId;
    @Column(nullable = false) private int quantity;
    @Column(name = "unit_price_minor", nullable = false) private long unitPriceMinor;
    @Column(name = "allocated_discount_minor", nullable = false) private long allocatedDiscountMinor;
    @Column(name = "line_total_minor", nullable = false) private long lineTotalMinor;

    protected QuoteLineEntity() { }

    public QuoteLineEntity(UUID id, UUID quoteId, String lineKey, String productId, String categoryId,
                           int quantity, long unitPriceMinor, long allocatedDiscountMinor, long lineTotalMinor) {
        this.id = id;
        this.quoteId = quoteId;
        this.lineKey = lineKey;
        this.productId = productId;
        this.categoryId = categoryId;
        this.quantity = quantity;
        this.unitPriceMinor = unitPriceMinor;
        this.allocatedDiscountMinor = allocatedDiscountMinor;
        this.lineTotalMinor = lineTotalMinor;
    }
}
