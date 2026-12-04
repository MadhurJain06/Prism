package com.prism.pricing.domain;

import java.util.Objects;

/** Immutable result of one sale-line return calculation. */
public record ReturnRefundResult(
        int returnedQuantity,
        long refundMinor,
        SaleLineAllocation updatedAllocation) {

    public ReturnRefundResult {
        if (returnedQuantity <= 0) throw new IllegalArgumentException("returnedQuantity must be positive");
        if (refundMinor < 0) throw new IllegalArgumentException("refundMinor must be nonnegative");
        Objects.requireNonNull(updatedAllocation, "updatedAllocation");
    }
}
