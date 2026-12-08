package com.carl.mall.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天会话：绑定订单 + 对端类型（SHOP/RIDER）。
 * user_id 固定为下单用户；peer_id 为商家ID 或 骑手ID（按 peer_type）。
 */
@Data
@TableName("t_chat_session")
public class ChatSession {

    /**
     * 广播表主键：雪花 ID（ASSIGN_ID）。
     * t_chat_session 是广播表，同一行会写入 ds0 / ds1 两份；若用 AUTO_INCREMENT，
     * 两实例各自计数会产生不同 id，导致 session_id 指向错乱，故必须应用侧生成。
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单ID（与订单服务一致） */
    private Long orderId;

    /** 对端类型：SHOP | RIDER */
    private String peerType;

    /** 下单用户ID */
    private Long userId;

    /** 商家ID 或 骑手ID */
    private Long peerId;

    /** 会话列表预览最新一条消息 */
    private String lastMsg;

    /** 最新消息时间 */
    private LocalDateTime lastTime;

    private LocalDateTime createTime;
}
