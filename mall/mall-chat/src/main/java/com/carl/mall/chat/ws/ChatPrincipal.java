package com.carl.mall.chat.ws;

import java.security.Principal;
import lombok.Getter;

/**
 * STOMP 会话身份：握手阶段从 JWT 解析 userId，并携带调用方角色上下文与商家/骑手实体ID。
 * identity() = 该调用方在聊天中的身份ID（用户=userId，商家/骑手=peerId）。
 */
@Getter
public class ChatPrincipal implements Principal {

    private final Long userId;
    private final String role;
    private final Long peerId;

    public ChatPrincipal(Long userId, String role, Long peerId) {
        this.userId = userId;
        this.role = role;
        this.peerId = peerId;
    }

    public Long identity() {
        return "USER".equals(role) ? userId : peerId;
    }

    @Override
    public String getName() {
        return String.valueOf(userId);
    }
}
