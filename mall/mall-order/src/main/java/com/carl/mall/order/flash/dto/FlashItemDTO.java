package com.carl.mall.order.flash.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 活动项视图对象（含实时库存）
 */
@Data
public class FlashItemDTO {
    private Long id;
    private Long activityId;
    private Long shopId;
    private Long dishId;
    private String dishName;
    private BigDecimal originPrice;
    private BigDecimal flashPrice;
    private Integer perLimit;
    private Integer status;
    /** 实时可用库存（来自 Redis，无则回退 DB） */
    private Integer stock;
    /** 已售 */
    private Integer sold;
    /** 可售总数 */
    private Integer total;
}
