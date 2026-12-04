package com.prism.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.prism.pricing.domain.ReturnRefundResult;
import com.prism.pricing.domain.SaleLineAllocation;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReturnRefundCalculatorTest {

    private static final UUID SALE_ID = UUID.fromString("00000000-0000-0000-0000-000000000123");
    private final ReturnRefundCalculator calculator = new ReturnRefundCalculator();

    @Test
    void fullReturnRefundsTheEntireOriginalAllocation() {
        var result = calculator.calculate(allocation(3, 101), 3);
        assertEquals(101, result.refundMinor());
        assertEquals(101, result.updatedAllocation().cumulativeRefundedDiscountMinor());
        assertEquals(3, result.updatedAllocation().cumulativeReturnedQuantity());
    }

    @Test
    void singlePartialReturnUsesCumulativeFloor() {
        var result = calculator.calculate(allocation(4, 100), 1);
        assertEquals(25, result.refundMinor());
        assertEquals(1, result.updatedAllocation().cumulativeReturnedQuantity());
        assertEquals(25, result.updatedAllocation().cumulativeRefundedDiscountMinor());
    }

    @Test
    void multiplePartialReturnsRefundOnlyCumulativeDifferences() {
        SaleLineAllocation state = allocation(3, 101);
        ReturnRefundResult first = calculator.calculate(state, 1);
        ReturnRefundResult second = calculator.calculate(first.updatedAllocation(), 1);
        ReturnRefundResult last = calculator.calculate(second.updatedAllocation(), 1);

        assertEquals(33, first.refundMinor());
        assertEquals(34, second.refundMinor());
        assertEquals(34, last.refundMinor());
        assertEquals(101, first.refundMinor() + second.refundMinor() + last.refundMinor());
    }

    @Test
    void repeatedRoundingIsBasedOnCumulativeReturnedQuantity() {
        SaleLineAllocation state = allocation(3, 10);
        ReturnRefundResult first = calculator.calculate(state, 1);
        ReturnRefundResult second = calculator.calculate(first.updatedAllocation(), 1);
        ReturnRefundResult finalReturn = calculator.calculate(second.updatedAllocation(), 1);

        assertEquals(3, first.refundMinor());
        assertEquals(3, second.refundMinor());
        assertEquals(4, finalReturn.refundMinor());
        assertEquals(10, first.refundMinor() + second.refundMinor() + finalReturn.refundMinor());
    }

    @Test
    void returningAllRemainingQuantityPaysOnlyTheRemainingCumulativeRefund() {
        SaleLineAllocation partiallyReturned = new SaleLineAllocation(SALE_ID, "line-a", 5, 101, 2, 40);
        var result = calculator.calculate(partiallyReturned, 3);
        assertEquals(61, result.refundMinor());
        assertEquals(101, result.updatedAllocation().cumulativeRefundedDiscountMinor());
        assertEquals(5, result.updatedAllocation().cumulativeReturnedQuantity());
    }

    @Test
    void overReturnIsRejected() {
        SaleLineAllocation partiallyReturned = new SaleLineAllocation(SALE_ID, "line-a", 3, 90, 2, 60);
        assertThrows(IllegalArgumentException.class, () -> calculator.calculate(partiallyReturned, 2));
    }

    @Test
    void zeroAndNegativeReturnQuantitiesAreRejected() {
        SaleLineAllocation state = allocation(3, 90);
        assertThrows(IllegalArgumentException.class, () -> calculator.calculate(state, 0));
        assertThrows(IllegalArgumentException.class, () -> calculator.calculate(state, -1));
    }

    @Test
    void largeIntermediateProductIsCalculatedExactlyWithoutOverflow() {
        SaleLineAllocation state = allocation(3, Long.MAX_VALUE);
        var result = calculator.calculate(state, 2);
        assertEquals(6_148_914_691_236_517_204L, result.refundMinor());
        assertEquals(result.refundMinor(), result.updatedAllocation().cumulativeRefundedDiscountMinor());
    }

    @Test
    void cumulativeRefundNeverExceedsOriginalAllocationAndInputStateIsUnchanged() {
        SaleLineAllocation original = allocation(7, 13);
        SaleLineAllocation state = original;
        long refunded = 0;
        for (int i = 0; i < 7; i++) {
            ReturnRefundResult result = calculator.calculate(state, 1);
            refunded = Math.addExact(refunded, result.refundMinor());
            assertEquals(result.updatedAllocation().cumulativeRefundedDiscountMinor(), refunded);
            state = result.updatedAllocation();
            assertEquals(true, refunded <= original.originalAllocatedDiscountMinor());
        }
        assertEquals(13, refunded);
        assertEquals(0, original.cumulativeReturnedQuantity());
        assertEquals(0, original.cumulativeRefundedDiscountMinor());
        assertNotSame(original, state);
    }

    private static SaleLineAllocation allocation(int soldQuantity, long discountMinor) {
        return new SaleLineAllocation(SALE_ID, "line-a", soldQuantity, discountMinor);
    }
}
