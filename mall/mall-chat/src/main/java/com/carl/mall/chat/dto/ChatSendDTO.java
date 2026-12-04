package com.carl.mall.chat.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * STOMP 发送消息体（身份从 WS 连接 Principal 获取，不在此传）。
 */
@Data
public class ChatSendDTO {

    private Long sessionId;

    /** TEXT | IMAGE | LOCATION | ORDER_CARD；缺省 TEXT */
    private String msgType;

    @NotBlank
    private String content;
}
