package com.carl.mall.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天消息。sender_id / receiver_id 使用「角色身份ID」：
 * 用户=user.userId；商家=order.shopId；骑手=order.riderId。
 */
@Data
@TableName("t_chat_message")
public class ChatMessage {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private Long senderId;

    /** 发送方角色：USER | SHOP | RIDER（与 senderId 共同标识发送者，避免 id 撞号） */
    private String senderRole;

    /** 历史兼容字段：群聊不使用单一接收者，保留列仅为兼容旧数据 */
    private Long receiverId;

    /** TEXT | IMAGE | LOCATION | ORDER_CARD | SYSTEM */
    private String msgType;

    private String content;

    /** 0 未读 / 1 已读（属性名 isRead 对应列名 is_read，避免别名 AS read 触发 MySQL 保留字） */
    @TableField("is_read")
    private Integer isRead;

    private LocalDateTime createTime;
}
