package com.prism.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.OrderLevelDiscountAllocation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrderLevelDiscountAllocatorTest {

    private final OrderLevelDiscountAllocator allocator = new OrderLevelDiscountAllocator();

    @Test
    void equalValueLinesBreakEqualRemaindersByAscendingLineId() {
        var result = allocate(cart(line("b", 100), line("a", 100)), Map.of(), 1);
        assertEquals(Map.of("a", 1L), result.lineAllocationsMinor());
        assertEquals(1, result.orderLevelDiscountMinor());
    }

    @Test
    void unequalValueLinesReceiveProportionalShares() {
        var result = allocate(cart(line("small", 100), line("large", 300)), Map.of(), 40);
        assertEquals(Map.of("large", 30L, "small", 10L), result.lineAllocationsMinor());
    }

    @Test
    void largestRemainderGoesToLineWithLargestFractionalShare() {
        var result = allocate(cart(line("a", 1), line("b", 2), line("c", 3)), Map.of(), 2);
        assertEquals(Map.of("b", 1L, "c", 1L), result.lineAllocationsMinor());
    }

    @Test
    void zeroValueLinesAreExcluded() {
        var result = allocate(cart(line("zero", 0), line("positive", 100)), Map.of(), 25);
        assertEquals(Map.of("positive", 25L), result.lineAllocationsMinor());
        assertFalse(result.lineAllocationsMinor().containsKey("zero"));
    }

    @Test
    void singleLineReceivesTheWholeOrderDiscount() {
        var result = allocate(cart(line("only", 90)), Map.of(), 55);
        assertEquals(Map.of("only", 55L), result.lineAllocationsMinor());
        assertEquals(55, result.orderLevelDiscountMinor());
    }

    @Test
    void largeAmountsUseExactIntegerProportionsBeyondLongIntermediateProducts() {
        long lineValue = 4_000_000_000_000_000_000L;
        var result = allocate(cart(line("a", lineValue), line("b", lineValue)), Map.of(), lineValue);
        assertEquals(Map.of("a", 2_000_000_000_000_000_000L,
                "b", 2_000_000_000_000_000_000L), result.lineAllocationsMinor());
    }

    @Test
    void overflowInOriginalCartTotalIsReported() {
        Cart cart = cart(line("a", Long.MAX_VALUE), line("b", 1));
        assertThrows(ArithmeticException.class, () -> allocator.allocate(cart, Map.of(), 1));
    }

    @Test
    void remainingLineCapacityIsRespected() {
        Cart cart = cart(line("a", 100), line("b", 100));
        var result = allocate(cart, Map.of("a", 80L), 50);
        assertEquals(Map.of("a", 20L, "b", 30L), result.lineAllocationsMinor());
    }

    @Test
    void allocatedAmountsAlwaysSumExactlyToAuditableOrderDiscount() {
        long amount = 7;
        OrderLevelDiscountAllocation result = allocate(cart(line("a", 2), line("b", 3), line("c", 5)), Map.of(), amount);
        long allocated = result.lineAllocationsMinor().values().stream()
                .mapToLong(Long::longValue).reduce(0, Math::addExact);
        assertEquals(amount, allocated);
        assertEquals(amount, result.orderLevelDiscountMinor());
    }

    @Test
    void cartAndMutableCallerOwnedAllocationMapAreUnchanged() {
        List<CartItem> sourceLines = new ArrayList<>(List.of(line("a", 100), line("b", 200)));
        Cart cart = new Cart("USD", sourceLines);
        Map<String, Long> existing = new HashMap<>();
        existing.put("a", 20L);
        List<CartItem> sourceBefore = List.copyOf(sourceLines);
        List<CartItem> cartBefore = List.copyOf(cart.items());
        Map<String, Long> existingBefore = Map.copyOf(existing);

        allocator.allocate(cart, existing, 30);

        assertEquals(sourceBefore, sourceLines);
        assertEquals(cartBefore, cart.items());
        assertEquals(existingBefore, existing);
    }

    private OrderLevelDiscountAllocation allocate(Cart cart, Map<String, Long> existing, long amount) {
        return allocator.allocate(cart, existing, amount);
    }

    private static Cart cart(CartItem... items) {
        return new Cart("USD", List.of(items));
    }

    private static CartItem line(String id, long priceMinor) {
        return new CartItem(id, "product-" + id, Optional.empty(), 1, priceMinor);
    }
}
