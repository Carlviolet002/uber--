package com.carl.mall.chat.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天消息视图。
 *
 * <p>id / sessionId 都是雪花 ID（19 位），超出 JS Number 安全整数范围（2^53-1，约 16 位），
 * 直接以数字下发会被前端 double 截断：去重（id 相等判定）会把两条消息判成同一条导致消息被吞，
 * 排序（Number(a.id) - Number(b.id)）差值变 0 导致乱序。故一律序列化为字符串。
 */
@Data
public class ChatMessageVO {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long sessionId;
    private Long senderId;
    /** 发送方角色 USER|SHOP|RIDER，供前端显示「谁说的」 */
    private String senderRole;
    private String msgType;
    private String content;
    private Integer read;
    private LocalDateTime createTime;
}
