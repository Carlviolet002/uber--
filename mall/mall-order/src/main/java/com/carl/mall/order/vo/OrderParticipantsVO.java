package com.carl.mall.order.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 订单参与者（供聊天服务校验会话归属）。
 * 字段名与 mall-chat 的 {@code com.carl.mall.chat.client.dto.OrderParticipants} 严格一致，
 * 以保证跨服务 JSON 反序列化正确（orderId / userId / shopId / riderId / status）。
 */
@Data
public class OrderParticipantsVO implements Serializable {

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
