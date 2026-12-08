package com.carl.mall.chat.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SessionVO {

    /** 会话 ID 为雪花 ID（19 位），序列化为字符串避免 JS 精度丢失（前端按字符串比较/拼 URL 均正常） */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long sessionId;
    private String orderNo;
    /** 订单所属店铺名（用户端/骑手端列表标题用） */
    private String shopName;
    private String peerType;
    private Long peerId;
    private String lastMsg;
    private LocalDateTime lastTime;
    /** 调用方在该会话的未读条数 */
    private Integer unread;
}
