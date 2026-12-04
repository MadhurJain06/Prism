package com.prism.pricing;

import com.prism.pricing.domain.ReturnRefundResult;
import com.prism.pricing.domain.SaleLineAllocation;
import java.math.BigInteger;
import java.util.Objects;

/** Calculates an exact incremental refund without changing sale-line state. */
public final class ReturnRefundCalculator {

    public ReturnRefundResult calculate(SaleLineAllocation allocation, int returnedQuantity) {
        Objects.requireNonNull(allocation, "allocation");
        if (returnedQuantity <= 0) throw new IllegalArgumentException("returnedQuantity must be positive");

        long cumulativeQuantity = Math.addExact((long) allocation.cumulativeReturnedQuantity(), returnedQuantity);
        if (cumulativeQuantity > allocation.originalSoldQuantity()) {
            throw new IllegalArgumentException("cumulative returned quantity exceeds original sold quantity");
        }
        int newCumulativeQuantity = Math.toIntExact(cumulativeQuantity);
        long newCumulativeRefund = cumulativeRefund(allocation.originalAllocatedDiscountMinor(),
                newCumulativeQuantity, allocation.originalSoldQuantity());
        long incrementalRefund = Math.subtractExact(newCumulativeRefund,
                allocation.cumulativeRefundedDiscountMinor());
        if (incrementalRefund < 0 || newCumulativeRefund > allocation.originalAllocatedDiscountMinor()) {
            throw new IllegalStateException("calculated refund violates original allocation bounds");
        }

        SaleLineAllocation updated = new SaleLineAllocation(allocation.sourceSaleId(), allocation.saleLineKey(),
                allocation.originalSoldQuantity(), allocation.originalAllocatedDiscountMinor(),
                newCumulativeQuantity, newCumulativeRefund);
        return new ReturnRefundResult(returnedQuantity, incrementalRefund, updated);
    }

    private static long cumulativeRefund(long allocationMinor, int returnedQuantity, int soldQuantity) {
        return BigInteger.valueOf(allocationMinor).multiply(BigInteger.valueOf(returnedQuantity))
                .divide(BigInteger.valueOf(soldQuantity)).longValueExact();
    }
}
