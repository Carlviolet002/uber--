package com.carl.mall.order.flash.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 秒杀菜单静态视图（CDN 可缓存）
 *
 * <p>动静分离：本对象只含活动发布后不随秒杀进程变化的静态字段，
 * 不含 stock/sold 等强动态字段。动态库存由 WebSocket 实时推送。
 * 因此该接口响应可被 CDN/nginx 缓存，不会因缓存陈旧导致用户看到过期库存。</p>
 */
@Data
public class FlashMenuVO {
    private Long id;
    private Long activityId;
    private Long shopId;
    private Long dishId;
    /** 菜品名 */
    private String dishName;
    /** 原价 */
    private BigDecimal originPrice;
    /** 秒杀价 */
    private BigDecimal flashPrice;
    /** 每人限购 */
    private Integer perLimit;
    /** 活动项状态（1=已上架） */
    private Integer status;
    /** 可售总数（活动配置，静态） */
    private Integer total;
}
