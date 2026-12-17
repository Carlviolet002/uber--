package com.carl.mall.order.service;

import com.carl.mall.order.sharding.TradeRoute;
import com.carl.mall.order.flash.service.inventory.MockFlashInventory;
import org.junit.jupiter.api.Test;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class TradeNumbersTest {
    @Test void concurrentMockSequence() {
        TradeNumbers numbers = new TradeNumbers();
        long unique = IntStream.range(0, 5000).parallel().mapToObj(i -> numbers.next(3))
                .peek(no -> assertEquals(Integer.valueOf(3),TradeRoute.decode(no))).distinct().count();
        assertEquals(5000L,unique);
    }

    @Test void refundCanBeRetried() {
        MockFlashInventory inventory = new MockFlashInventory();
        inventory.warmup(8, 5);
        assertEquals(3L,inventory.grab(8, 9, 2, 2, true));
        inventory.refundOnce(8,9,2,"ref");
        inventory.refundOnce(8,9,2,"ref");
        assertEquals(Long.valueOf(5),inventory.getAvailable(8));
        assertEquals(3L,inventory.grab(8, 9, 2, 2, true));
    }
}
