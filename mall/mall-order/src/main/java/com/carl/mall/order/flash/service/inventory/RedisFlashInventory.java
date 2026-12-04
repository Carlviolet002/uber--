package com.carl.mall.order.flash.service.inventory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 真实库存（Redis + Lua 原子扣减）
 */
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class RedisFlashInventory implements FlashInventory {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> grabScript;
    private final RedisScript<Long> refundScript;

    public RedisFlashInventory(StringRedisTemplate redis,
                              RedisScript<Long> flashGrabScript,
                              RedisScript<Long> flashRefundScript) {
        this.redis = redis;
        this.grabScript = flashGrabScript;
        this.refundScript = flashRefundScript;
    }

    private String stockKey(long itemId) { return "flash:stock:" + itemId; }
    private String boughtKey(long itemId, long userId) { return "flash:bought:" + itemId + ":" + userId; }
    private String openKey(long itemId) { return "flash:open:" + itemId; }

    @Override
    public long grab(long itemId, long userId, int num, int perLimit, boolean open) {
        Long res = redis.execute(grabScript,
                List.of(stockKey(itemId), boughtKey(itemId, userId)),
                String.valueOf(num), String.valueOf(perLimit), open ? "1" : "0");
        return res == null ? -1 : res;
    }

    @Override
    public void refund(long itemId, long userId, int num) {
        redis.execute(refundScript,
                List.of(stockKey(itemId), boughtKey(itemId, userId)),
                String.valueOf(num));
    }

    @Override
    public void warmup(long itemId, int available) {
        redis.opsForValue().set(stockKey(itemId), String.valueOf(available));
        redis.opsForValue().set(openKey(itemId), "1");
    }

    @Override
    public Long getAvailable(long itemId) {
        String v = redis.opsForValue().get(stockKey(itemId));
        return v == null ? null : Long.parseLong(v);
    }

    @Override
    public void markOpen(long itemId, boolean open) {
        if (open) {
            redis.opsForValue().set(openKey(itemId), "1");
        } else {
            redis.delete(openKey(itemId));
        }
    }

    @Override
    public boolean isOpen(long itemId) {
        return Boolean.TRUE.equals(redis.hasKey(openKey(itemId)));
    }
}
