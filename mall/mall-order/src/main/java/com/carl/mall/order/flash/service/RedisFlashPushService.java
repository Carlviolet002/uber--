package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.dto.FlashOrderResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * real 模式：经 Redis pub/sub 广播推送（跨实例）
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class RedisFlashPushService implements FlashPushService {

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public RedisFlashPushService(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public void pushResult(Long userId, FlashOrderResult result) {
        try {
            redis.convertAndSend("flash:pub:result:" + userId, mapper.writeValueAsString(result));
        } catch (Exception e) {
            log.warn("[flash-push] 推送结果失败 userId={} err={}", userId, e.getMessage());
        }
    }

    @Override
    public void pushStock(Long itemId, Long remaining) {
        try {
            redis.convertAndSend("flash:pub:stock:" + itemId,
                    mapper.writeValueAsString(Map.of("itemId", itemId, "stock", remaining)));
        } catch (Exception e) {
            log.warn("[flash-push] 推送库存失败 itemId={} err={}", itemId, e.getMessage());
        }
    }
}
