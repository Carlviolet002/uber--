package com.carl.mall.chat.ws;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * STOMP 入站拦截器：CONNECT 阶段将握手阶段存入 attributes 的身份封装为 {@link ChatPrincipal}，
 * 供 {@code @MessageMapping} 方法通过 Principal 参数获取调用方身份。
 */
@Component
public class ChatChannelInterceptor implements ChannelInterceptor {

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
            Map<String, Object> attrs = accessor.getSessionAttributes();
            if (attrs != null && attrs.get("chatUserId") != null) {
                Long userId = (Long) attrs.get("chatUserId");
                String role = (String) attrs.get("chatRole");
                Long peerId = (Long) attrs.get("chatPeerId");
                accessor.setUser(new ChatPrincipal(userId, role, peerId));
            }
        }
        return message;
    }
}
