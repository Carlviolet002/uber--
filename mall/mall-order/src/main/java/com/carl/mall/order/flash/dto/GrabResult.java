package com.carl.mall.order.flash.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 抢购受理返回（快路径）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GrabResult {
    /** 是否受理成功（已扣减库存，等待异步落单） */
    private boolean accepted;
    private String message;
    private Long activityItemId;
    private Integer remaining;
}
