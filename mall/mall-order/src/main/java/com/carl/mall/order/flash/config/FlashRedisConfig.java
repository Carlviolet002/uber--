package com.carl.mall.order.flash.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * 神抢手 Lua 脚本 Bean
 */
@Configuration
public class FlashRedisConfig {

    @Bean
    public RedisScript<Long> flashGrabScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/flash_grab.lua"));
        script.setResultType(Long.class);
        return script;
    }

    @Bean
    public RedisScript<Long> flashRefundScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/flash_refund.lua"));
        script.setResultType(Long.class);
        return script;
    }

    /** 令牌桶限流脚本（仅 real 模式，mock 模式无 Redis 不加载） */
    @Bean
    @ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false", matchIfMissing = false)
    public RedisScript<Long> tokenBucketScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/token_bucket.lua"));
        script.setResultType(Long.class);
        return script;
    }
}
