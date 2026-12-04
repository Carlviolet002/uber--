package com.carl.mall.order.flash.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 神抢手配置
 */
@Component
@ConfigurationProperties(prefix = "mall.flash")
@Data
public class FlashProperties {
    /** 是否开启秒杀模块 */
    private boolean enabled = true;
    /** WS 不可用时前端降级轮询 */
    private boolean wsFallbackEnabled = true;
    /** 默认限购 */
    private int perLimitDefault = 1;
    /** 用户级抢购限流（令牌桶，个/秒） */
    private int rateLimitUser = 5;
    /** 全局抢购限流（令牌桶，个/秒） */
    private int rateLimitGlobal = 200;
    /** 对账定时（默认 30s） */
    private String reconcileCron = "0/30 * * * * ?";
    /** 抢购去重键 TTL（分钟） */
    private int grabLogTtlMinutes = 10;
}
