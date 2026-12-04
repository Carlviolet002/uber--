package com.carl.mall.order.flash.dto;

import lombok.Data;

/**
 * 异步落单结果（经 WS / Redis pub-sub 推给用户）
 */
@Data
public class FlashOrderResult {
    /** success / fail */
    private String status;
    private Long itemId;
    private Long userId;
    private String orderNo;
    private String message;
}
