package com.carl.mall.order.flash.service.inventory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存库存（mock 模式，无 Redis）
 */
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "true")
public class MockFlashInventory implements FlashInventory {

    private final ConcurrentHashMap<Long, Integer> stock = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Boolean> open = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> bought = new ConcurrentHashMap<>();

    @Override
    public synchronized long grab(long itemId, long userId, int num, int perLimit, boolean openFlag) {
        if (!openFlag) {
            return -3;
        }
        int s = stock.getOrDefault(itemId, 0);
        int b = bought.getOrDefault(itemId + ":" + userId, 0);
        if (s < num) {
            return -1;
        }
        if (b + num > perLimit) {
            return -2;
        }
        stock.put(itemId, s - num);
        bought.put(itemId + ":" + userId, b + num);
        return s - num;
    }

    private final java.util.Set<String> refunded = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override
    public synchronized void refundOnce(long itemId, long userId, int num, String reference) {
        if (refunded.add(reference)) refund(itemId, userId, num);
    }

    @Override
    public synchronized void refund(long itemId, long userId, int num) {
        stock.merge(itemId, num, Integer::sum);
        bought.merge(itemId + ":" + userId, -num, (a, b) -> Math.max(0, a + b));
    }

    @Override
    public void warmup(long itemId, int available) {
        stock.putIfAbsent(itemId, available);
        open.put(itemId, true);
    }

    @Override
public Long getAvailable(long itemId) {
        return stock.getOrDefault(itemId, 0).longValue();
    }

    @Override
    public void markOpen(long itemId, boolean openFlag) {
        open.put(itemId, openFlag);
    }

    @Override
    public boolean isOpen(long itemId) {
        return open.getOrDefault(itemId, false);
    }
}
