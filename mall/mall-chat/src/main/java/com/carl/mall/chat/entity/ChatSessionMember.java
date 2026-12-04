package com.carl.mall.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单群聊成员。role + identity_id 唯一定位一个成员：
 * USER=userId / SHOP=shopId / RIDER=riderId。
 */
@Data
@TableName("t_chat_session_member")
public class ChatSessionMember {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    /** USER | SHOP | RIDER */
    private String role;

    /** 聊天身份ID：USER=userId，SHOP=shopId，RIDER=riderId */
    private Long identityId;

    /** 已读游标：已读到该会话的最大消息ID */
    private Long lastReadMessageId;

    private LocalDateTime joinTime;
}
