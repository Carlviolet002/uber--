package com.carl.mall.order.flash;

import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * real 模式：Redis Lua 原子判定。
 * actKey 按活动级共享（时段只读），stock/grab/tx/applied 按 item 级隔离。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class RedisFlashInventory implements FlashInventory {

    private final StringRedisTemplate redis;
    private final FlashProperties props;
    private final DefaultRedisScript<Long> grabScript;
    private final DefaultRedisScript<Long> refundScript;

    public RedisFlashInventory(StringRedisTemplate redis, FlashProperties props) {
        this.redis = redis;
        this.props = props;
        this.grabScript = script("lua/flash_grab.lua");
        this.refundScript = script("lua/flash_refund.lua");
    }

    private DefaultRedisScript<Long> script(String path) {
        DefaultRedisScript<Long> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource(path));
        s.setResultType(Long.class);
        return s;
    }

    @Override
    public void preload(FlashActivity a, FlashItem item, int stock, long ttlSeconds) {
        int round = a.getRound() == null ? 1 : a.getRound();
        String actKey = actKey(a.getId(), round);
        String stockKey = stockKey(item.getId(), round);
        String appliedKey = appliedKey(item.getId(), round);

        // 活动级元信息（只读，多 item 共享，重复覆盖无害）
        Map<String, String> meta = new HashMap<>();
        meta.put("startAt", String.valueOf(toMillis(a.getStartAt())));
        meta.put("endAt", String.valueOf(toMillis(a.getEndAt())));
        meta.put("ttl", String.valueOf(ttlSeconds));
        meta.put("limitPerUser", String.valueOf(a.getLimitPerUser() == null ? 1 : a.getLimitPerUser()));
        redis.opsForHash().putAll(actKey, meta);
        redis.expire(actKey, Duration.ofSeconds(ttlSeconds));

        // 幂等核心：只有 key 不存在才初始化库存；重复预热 / 重启都不回弹已抢库存
        Boolean created = redis.opsForValue()
                .setIfAbsent(stockKey, String.valueOf(stock), Duration.ofSeconds(ttlSeconds));
        String applied = redis.opsForValue().get(appliedKey);
        if (!Boolean.TRUE.equals(created) && applied != null) {
            int delta = stock - Integer.parseInt(applied);
            if (delta != 0) {
                redis.opsForValue().increment(stockKey, delta);
                log.info("[flash] 库存差值调整 itemId={} delta={}", item.getId(), delta);
            }
        }
        redis.opsForValue().set(appliedKey, String.valueOf(stock), Duration.ofSeconds(ttlSeconds));
        redis.expire(stockKey, Duration.ofSeconds(ttlSeconds));

        if (Boolean.TRUE.equals(created)) {
            log.info("[flash] 首次预热 itemId={} actId={} stock={}", item.getId(), a.getId(), stock);
        } else {
            log.info("[flash] 重复预热跳过重置 itemId={}", item.getId());
        }
    }

    @Override
    public long grab(long activityId, long itemId, int round, long userId, String txId) {
        List<String> keys = List.of(
                actKey(activityId, round),
                stockKey(itemId, round),
                grabKey(itemId, round),
                txKey(itemId, round));
        Long r = redis.execute(grabScript, keys, String.valueOf(userId), txId);
        return r == null ? -1L : r;
    }

    @Override
    public Integer remaining(long itemId, int round) {
        String v = redis.opsForValue().get(stockKey(itemId, round));
        return v == null ? null : Integer.valueOf(v);
    }

    @Override
    public boolean refund(long itemId, int round, String txId) {
        List<String> keys = List.of(txKey(itemId, round), grabKey(itemId, round), stockKey(itemId, round));
        Long r = redis.execute(refundScript, keys, txId);
        return r != null && r == 1L;
    }

    private String actKey(long actId, int round) {
        return props.getRedisPrefix() + "act:" + actId + ":" + round;
    }

    private String stockKey(long itemId, int round) {
        return props.getRedisPrefix() + "stock:" + itemId + ":" + round;
    }

    private String grabKey(long itemId, int round) {
        return props.getRedisPrefix() + "grab:" + itemId + ":" + round;
    }

    private String txKey(long itemId, int round) {
        return props.getRedisPrefix() + "tx:" + itemId + ":" + round;
    }

    private String appliedKey(long itemId, int round) {
        return props.getRedisPrefix() + "applied:" + itemId + ":" + round;
    }

    private long toMillis(LocalDateTime t) {
        return t == null ? 0L : t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
