package com.carl.mall.order.flash.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 秒杀配置外化：全部字段有默认值，yml 零改动；
 * 通过环境变量 MALL_FLASH_* 覆盖（Spring Boot relaxed binding）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "mall.flash")
public class FlashProperties {

    /** 活动总开关：false 时前端入口隐藏、后端 grab 直接拒绝，回退普通下单 */
    private boolean enabled = true;

    /** Redis key 前缀，与普通订单缓存 o:* 隔离 */
    private String redisPrefix = "flash:";

    /** 开场前多少秒开始预热 */
    private long preloadAheadSeconds = 30;

    /** key TTL 在 endAt 基础上额外延长（支付超时 + 对账窗口） */
    private long ttlExtraMinutes = 45;

    /** Outbox eventType，同时作为 RabbitMQ routingKey */
    private String eventType = "flash.grab";

    /** 「排队中」结果缓存 TTL（秒），阶段 3 Consumer 会改为 SUCCESS */
    private int resultTtlSeconds = 1800;
}
