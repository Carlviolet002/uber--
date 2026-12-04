package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.config.FlashProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 令牌桶限流单测（mock 模式，本地桶，无 Redis 依赖）。
 *
 * <p>验证：桶容量=速率，连续请求达到容量后被拒绝；暂停后按速率补充令牌再次放行。
 */
class FlashRateLimiterTest {

    private FlashRateLimiter limiter(int userRate, int globalRate) {
        FlashProperties props = new FlashProperties();
        props.setRateLimitUser(userRate);
        props.setRateLimitGlobal(globalRate);
        // mock=true → 走本地令牌桶（new 出来的实例 @Autowired 字段为 null）
        return new FlashRateLimiter(props, true);
    }

    @Test
    void userLevelLimit() {
        // 用户级 rate=3，全局关闭（0）→ 同一用户连续 3 次放行，第 4 次拒绝
        FlashRateLimiter l = limiter(3, 0);
        Long user = 1001L;
        assertTrue(l.allow(user));
        assertTrue(l.allow(user));
        assertTrue(l.allow(user));
        assertFalse(l.allow(user), "第 4 次应被用户级限流拒绝");
    }

    @Test
    void globalLevelLimit() {
        // 用户级关闭，全局 rate=2 → 不同用户前 2 次放行，第 3 次拒绝
        FlashRateLimiter l = limiter(0, 2);
        assertTrue(l.allow(1L));
        assertTrue(l.allow(2L));
        assertFalse(l.allow(3L), "第 3 次应被全局限流拒绝");
    }

    @Test
    void differentUsersHaveIndependentBuckets() {
        // 用户级 rate=1：用户A用完令牌后，用户B仍有自己的令牌
        FlashRateLimiter l = limiter(1, 0);
        assertTrue(l.allow(1L));
        assertFalse(l.allow(1L), "用户A第2次拒绝");
        assertTrue(l.allow(2L), "用户B独立桶，仍放行");
    }

    @Test
    void refillAfterWait() throws InterruptedException {
        // rate=2（每 500ms 补 1 个）：用完后等待 600ms，令牌补充，再次放行
        FlashRateLimiter l = limiter(2, 0);
        Long user = 9L;
        assertTrue(l.allow(user));
        assertTrue(l.allow(user));
        assertFalse(l.allow(user));
        Thread.sleep(600);
        assertTrue(l.allow(user), "等待后令牌补充，应再次放行");
    }

    @Test
    void zeroRateMeansDisabled() {
        // 两层都关闭（0）→ 全部放行
        FlashRateLimiter l = limiter(0, 0);
        for (int i = 0; i < 20; i++) {
            assertTrue(l.allow(7L));
        }
    }
}
