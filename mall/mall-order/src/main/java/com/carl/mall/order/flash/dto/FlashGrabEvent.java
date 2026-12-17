package com.carl.mall.order.flash.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 抢购成功事件（经 MQ 异步落单；mock 模式直接同步处理）
 */
@Data
public class FlashGrabEvent implements Serializable {
    private String traceId;
    private Long userId;
    private Long itemId;
    private Long activityId;
    private Long shopId;
    private Long dishId;
    private BigDecimal flashPrice;
    private Integer num;
    private String idempotentKey;
}
