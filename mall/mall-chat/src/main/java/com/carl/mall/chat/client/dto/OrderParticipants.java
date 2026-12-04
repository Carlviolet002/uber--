package com.carl.mall.chat.client.dto;

import lombok.Data;

/**
 * 订单参与者（与订单服务 /internal/order/{orderNo}/participants 返回的 VO 对应）。
 */
@Data
public class OrderParticipants {

    /** 订单主键 */
    private Long orderId;

    /** 订单编号（供聊天室标题展示） */
    private String orderNo;

    /** 下单用户ID */
    private Long userId;

    /** 商家ID */
    private Long shopId;

    /** 骑手ID（未接单时为 null） */
    private Long riderId;

    /** 订单状态 */
    private Integer status;
}
