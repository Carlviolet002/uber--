package com.carl.mall.order.service;

import com.carl.mall.common.exception.BizException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;

/** 第 15 位 0 标记新格式。每个槽每秒 100000 个序号，超限拒绝，禁止回绕。 */
@Component
public class TradeNumbers {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", java.util.Locale.ROOT);
    private static final DefaultRedisScript<Long> NEXT = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],86400) end; return n",Long.class);
    private final StringRedisTemplate redis;
    private String previous = "";
    private int sequence;

    @org.springframework.beans.factory.annotation.Autowired
    public TradeNumbers(@Value("${mall.mock.enabled:true}") boolean mock, ObjectProvider<StringRedisTemplate> provider) {
        redis = mock ? null : provider.getObject();
    }

    TradeNumbers() { redis = null; }

    private synchronized long local(String second) {
        if (!previous.equals(second)) { previous = second; sequence = 0; }
        return ++sequence;
    }

    String next(int slot) {
        String second = FORMAT.format(LocalDateTime.now());
        Long value = redis == null ? Long.valueOf(local(second))
                : redis.execute(NEXT,java.util.List.of("mall:trade:no:" + second + ":" + slot));
        if (value == null || value < 1 || value > 100000) throw new BizException("订单序号暂不可用");
        return second + "0" + String.format(java.util.Locale.ROOT,"%05d",value - 1) + slot;
    }
}
