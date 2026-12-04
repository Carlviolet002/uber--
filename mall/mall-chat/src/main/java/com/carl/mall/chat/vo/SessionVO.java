package com.carl.mall.chat.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SessionVO {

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
