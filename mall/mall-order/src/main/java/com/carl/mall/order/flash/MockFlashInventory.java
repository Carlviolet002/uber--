package com.carl.mall.order.flash;

import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * mock 模式：内存版原子判定，零中间件。
 * 按 itemId 分桶 + 按活动 id 加锁，锁内逐步复刻 Lua 五步，返回语义与 real 一致。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "true", matchIfMissing = true)
public class MockFlashInventory implements FlashInventory {

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final FlashProperties props;

    public MockFlashInventory(FlashProperties props) {
        this.props = props;
    }

    private static class State {
        boolean initialized;
        int stock;
        int appliedStock;
        long startAt;
        long endAt;
        long ttlAt;
        int limitPerUser = 1;
        final Set<Long> grabbed = ConcurrentHashMap.newKeySet();
        final Map<String, String> tx = new ConcurrentHashMap<>();
    }

    @Override
    public void preload(FlashActivity a, FlashItem item, int stock, long ttlSeconds) {
        State s = states.computeIfAbsent(key(item.getId(), roundOf(a)), k -> new State());
        synchronized (s) {
            if (!s.initialized) {
                s.stock = stock;
                s.initialized = true;
            } else {
                int delta = stock - s.appliedStock;
                if (delta != 0) {
                    s.stock += delta;
                    log.info("[flash-mock] 库存差值调整 itemId={} delta={}", item.getId(), delta);
                }
            }
            s.appliedStock = stock;
            s.startAt = toMillis(a.getStartAt());
            s.endAt = toMillis(a.getEndAt());
            s.limitPerUser = a.getLimitPerUser() == null ? 1 : a.getLimitPerUser();
            s.ttlAt = System.currentTimeMillis() + ttlSeconds * 1000;
        }
    }

    @Override
    public long grab(long activityId, long itemId, int round, long userId, String txId) {
        State s = states.get(key(itemId, round));
        if (s == null) {
            return -1; // 未预热：fail-closed
        }
        synchronized (s) {
            long now = System.currentTimeMillis();
            if (now > s.ttlAt || now > s.endAt) return -2;
            if (now < s.startAt) return -1;
            if (s.limitPerUser > 0 && s.grabbed.contains(userId)) return -3;
            if (s.stock <= 0) return -4;

            s.stock--;
            s.grabbed.add(userId);
            s.tx.put(txId, String.valueOf(userId));
            return 1;
        }
    }

    @Override
    public Integer remaining(long itemId, int round) {
        State s = states.get(key(itemId, round));
        return s == null ? null : s.stock;
    }

    @Override
    public boolean refund(long itemId, int round, String txId) {
        State s = states.get(key(itemId, round));
        if (s == null) return false;
        synchronized (s) {
            String uid = s.tx.remove(txId);
            if (uid == null) return false; // 已回补过：幂等
            s.stock++;
            s.grabbed.remove(Long.parseLong(uid));
            return true;
        }
    }

    private String key(long itemId, int round) {
        return props.getRedisPrefix() + "stock:" + itemId + ":" + round;
    }

    private int roundOf(FlashActivity a) {
        return a.getRound() == null ? 1 : a.getRound();
    }

    private long toMillis(LocalDateTime t) {
        return t == null ? 0L : t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
