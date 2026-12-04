package com.prism.pricing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CartTest {

    @Test
    void rejectsNonPositiveQuantityAndNegativePrice() {
        assertThrows(IllegalArgumentException.class,
                () -> new CartItem("line", "product", Optional.empty(), 0, 100));
        assertThrows(IllegalArgumentException.class,
                () -> new CartItem("line", "product", Optional.empty(), 1, -1));
    }

    @Test
    void calculatesTotalsInMinorUnits() {
        Cart cart = new Cart("USD", List.of(
                new CartItem("a", "p1", Optional.of("c1"), 3, 125),
                new CartItem("b", "p2", Optional.empty(), 2, 250)));

        assertEquals(875, cart.originalTotalMinor());
    }

    @Test
    void detectsLineAndCartTotalOverflow() {
        CartItem overflowingLine = new CartItem("a", "p1", Optional.empty(), 2, Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, overflowingLine::lineTotalMinor);

        Cart cart = new Cart("USD", List.of(
                new CartItem("a", "p1", Optional.empty(), 1, Long.MAX_VALUE),
                new CartItem("b", "p2", Optional.empty(), 1, 1)));
        assertThrows(ArithmeticException.class, cart::originalTotalMinor);
    }
}
