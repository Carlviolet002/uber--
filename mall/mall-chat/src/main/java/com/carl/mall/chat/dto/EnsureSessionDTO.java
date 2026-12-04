package com.carl.mall.chat.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 解析/创建订单群请求（一单一群，peerType 已废弃，保留字段仅为兼容旧客户端）。
 */
@Data
public class EnsureSessionDTO {

    @NotBlank
    private String orderNo;

    /** 兼容字段：群聊模型下忽略 */
    private String peerType;

    /** 调用方角色上下文：USER | SHOP | RIDER */
    private String role;

    /** SHOP/RIDER 调用方传入自身实体ID（服务端校验归属） */
    private Long peerId;
}
