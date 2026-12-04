package com.carl.mall.chat.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ChatMessageVO {

    private Long id;
    private Long sessionId;
    private Long senderId;
    /** 发送方角色 USER|SHOP|RIDER，供前端显示「谁说的」 */
    private String senderRole;
    private String msgType;
    private String content;
    private Integer read;
    private LocalDateTime createTime;
}
