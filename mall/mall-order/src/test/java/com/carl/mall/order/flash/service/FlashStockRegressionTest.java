package com.carl.mall.order.flash.service;

import com.carl.mall.order.config.MqConfig;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.*;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import com.carl.mall.order.flash.service.inventory.RedisFlashInventory;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlashStockRegressionTest {
    @Test void orderDeclaresDurableRiderQueue() {
        var queue = new MqConfig().orderRiderQueue();
        assertEquals("q.order.rider", queue.getName());
        assertTrue(queue.isDurable());
        assertFalse(queue.isAutoDelete());
        assertFalse(queue.isExclusive());
    }

    @Test void warmupSubtractsPendingAndCompletedEvenWithStaleSnapshot() {
        var items = mock(FlashItemMapper.class);
        var stocks = mock(FlashStockMapper.class);
        var grabs = mock(FlashGrabLogMapper.class);
        var inventory = mock(FlashInventory.class);
        var item = new FlashItem();
        item.setId(5L);
        var stock = new FlashStock();
        stock.setTotal(10);
        stock.setAvailable(0);
        when(items.selectList(any())).thenReturn(List.of(item));
        when(stocks.selectOne(any())).thenReturn(stock);
        when(grabs.reserved(5L)).thenReturn(0L, 4L);
        var warmup = new FlashStockWarmup(items, stocks, inventory, null, grabs, false);
        warmup.warmupActivity(1L);
        verify(inventory).warmup(5L, 10);
        warmup.warmupActivity(1L);
        verify(inventory).warmup(5L, 6);
    }

    @Test void signupMakesAllUnitsAvailable() {
        var stock = FlashItemService.initialStock(5L, 10);
        assertEquals(10, stock.getAvailable());
        assertEquals(10, stock.getTotal());
        assertEquals(0, stock.getSold());
        assertEquals(10, FlashStockWarmup.remaining(10, null));
    }

    @Test void rejectsInvalidLedger() {
        assertThrows(IllegalStateException.class, () -> FlashStockWarmup.remaining(3, 4L));
        assertEquals(0, FlashStockWarmup.remaining(3, 3L));
    }

    @Test void restartDoesNotOverwriteLiveReservations() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        new RedisFlashInventory(redis, null, null).warmup(5L, 10);
        verify(values).setIfAbsent("flash:stock:5", "10");
        verify(values, never()).set(eq("flash:stock:5"), anyString());
    }
}
