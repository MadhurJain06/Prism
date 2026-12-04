package com.prism.pricing.domain;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/** Immutable sale-line discount allocation with cumulative return state. */
public record SaleLineAllocation(
        UUID sourceSaleId,
        String saleLineKey,
        int originalSoldQuantity,
        long originalAllocatedDiscountMinor,
        int cumulativeReturnedQuantity,
        long cumulativeRefundedDiscountMinor) {

    public SaleLineAllocation {
        Objects.requireNonNull(sourceSaleId, "sourceSaleId");
        Objects.requireNonNull(saleLineKey, "saleLineKey");
        if (saleLineKey.isBlank()) throw new IllegalArgumentException("saleLineKey must not be blank");
        if (originalSoldQuantity <= 0) throw new IllegalArgumentException("originalSoldQuantity must be positive");
        if (originalAllocatedDiscountMinor < 0) {
            throw new IllegalArgumentException("originalAllocatedDiscountMinor must be nonnegative");
        }
        if (cumulativeReturnedQuantity < 0 || cumulativeReturnedQuantity > originalSoldQuantity) {
            throw new IllegalArgumentException("cumulativeReturnedQuantity must be within the sold quantity");
        }
        if (cumulativeRefundedDiscountMinor < 0
                || cumulativeRefundedDiscountMinor > originalAllocatedDiscountMinor) {
            throw new IllegalArgumentException("cumulativeRefundedDiscountMinor must be within the original allocation");
        }
        long expectedRefund = cumulativeRefund(originalAllocatedDiscountMinor,
                cumulativeReturnedQuantity, originalSoldQuantity);
        if (cumulativeRefundedDiscountMinor != expectedRefund) {
            throw new IllegalArgumentException("cumulative refund must match returned quantity allocation");
        }
    }

    public SaleLineAllocation(UUID sourceSaleId, String saleLineKey,
                              int originalSoldQuantity, long originalAllocatedDiscountMinor) {
        this(sourceSaleId, saleLineKey, originalSoldQuantity, originalAllocatedDiscountMinor, 0, 0);
    }

    private static long cumulativeRefund(long allocation, int returned, int sold) {
        return BigInteger.valueOf(allocation).multiply(BigInteger.valueOf(returned))
                .divide(BigInteger.valueOf(sold)).longValueExact();
    }
}
