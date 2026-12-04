package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.config.FlashProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 神抢手令牌桶限流（双层：全局 + 用户级）。
 *
 * <p>双模兼容：
 * <ul>
 *   <li>real 模式：Redis + Lua 原子取令牌（分布式，多实例共享同一桶）；</li>
 *   <li>mock 模式：本地内存令牌桶（无 Redis 依赖，单实例足够）。</li>
 * </ul>
 *
 * <p>令牌桶语义：桶容量 = 每秒速率（允许 1 秒突发），按流逝时间线性补充，
 * 与限流之间是"允许短时突发 + 长期限速"，比固定窗口更平滑（无窗口临界双倍突刺）。
 */
@Slf4j
@Service
public class FlashRateLimiter {

    /** 全局桶 key（所有用户共享） */
    private static final String GLOBAL_KEY = "flash:rate:global";
    /** 用户桶 key 前缀 */
    private static final String USER_KEY_PREFIX = "flash:rate:user:";

    private final FlashProperties props;
    private final boolean mockEnabled;

    /** real 模式注入（mock 模式为 null） */
    @Autowired(required = false)
    private StringRedisTemplate redis;

    @Autowired(required = false)
    @Qualifier("tokenBucketScript")
    private RedisScript<Long> tokenBucketScript;

    /** mock 模式的本地桶 */
    private final ConcurrentHashMap<String, LocalBucket> localBuckets = new ConcurrentHashMap<>();

    public FlashRateLimiter(FlashProperties props,
                            @org.springframework.beans.factory.annotation.Value("${mall.mock.enabled:false}") boolean mockEnabled) {
        this.props = props;
        this.mockEnabled = mockEnabled;
    }

    /**
     * 抢购限流校验：先用户级、再全局级，两层都放行才通过。
     * 先判用户级可避免狂点用户白白消耗全局令牌。
     *
     * @return true 放行；false 被限流
     */
    public boolean allow(Long userId) {
        // 配置值防御：<=0 表示关闭该层限流
        int userRate = props.getRateLimitUser();
        int globalRate = props.getRateLimitGlobal();

        if (userRate > 0 && !acquire(USER_KEY_PREFIX + userId, userRate, userRate)) {
            log.warn("[flash限流] 用户级限流 userId={} rate={}", userId, userRate);
            return false;
        }
        if (globalRate > 0 && !acquire(GLOBAL_KEY, globalRate, globalRate)) {
            log.warn("[flash限流] 全局限流触发 rate={}", globalRate);
            return false;
        }
        return true;
    }

    /** 取一个令牌：real 走 Lua，mock 走本地桶 */
    private boolean acquire(String key, int capacity, int rate) {
        if (mockEnabled || redis == null || tokenBucketScript == null) {
            return acquireLocal(key, capacity, rate);
        }
        try {
            Long result = redis.execute(tokenBucketScript,
                    Collections.singletonList(key),
                    String.valueOf(capacity), String.valueOf(rate),
                    String.valueOf(System.currentTimeMillis()), "1");
            return Long.valueOf(1L).equals(result);
        } catch (Exception e) {
            // Redis 异常时降级放行（限流是保护手段，不能因为限流组件故障阻断业务）
            log.warn("[flash限流] Redis 异常，降级放行 key={} err={}", key, e.getMessage());
            return true;
        }
    }

    /** 本地令牌桶（mock 模式 / Redis 不可用时） */
    private boolean acquireLocal(String key, int capacity, int rate) {
        LocalBucket b = localBuckets.computeIfAbsent(key, k -> new LocalBucket(capacity, rate));
        synchronized (b) {
            long now = System.currentTimeMillis();
            double elapsed = Math.max(0, now - b.lastRefill) / 1000.0;
            b.tokens = Math.min(capacity, b.tokens + elapsed * rate);
            b.lastRefill = now;
            if (b.tokens >= 1) {
                b.tokens -= 1;
                return true;
            }
            return false;
        }
    }

    /** 本地桶状态 */
    private static class LocalBucket {
        double tokens;
        long lastRefill;
        final int capacity;
        final int rate;
        LocalBucket(int capacity, int rate) {
            this.tokens = capacity;
            this.lastRefill = System.currentTimeMillis();
            this.capacity = capacity;
            this.rate = rate;
        }
    }

    /** 供单测/管理端查看本地桶状态 */
    public Map<String, Double> localBucketSnapshot() {
        Map<String, Double> snapshot = new ConcurrentHashMap<>();
        localBuckets.forEach((k, b) -> {
            synchronized (b) { snapshot.put(k, b.tokens); }
        });
        return snapshot;
    }
}
