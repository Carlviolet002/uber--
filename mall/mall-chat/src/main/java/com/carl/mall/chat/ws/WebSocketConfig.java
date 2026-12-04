package com.carl.mall.chat.ws;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket 配置。
 * <p>端点 <code>/ws/chat</code>：放在 /ws/ 前缀下，复用网关 JWT 白名单（path.startsWith("/ws/") 直接放行），
 * 前端经 vite 代理 /ws → 网关 → mall-chat。握手携带 token/role/peerId 查询参数。</p>
 * <p>应用前缀 /app（客户端发往 /app/chat/send）；广播前缀 /topic（订阅 /topic/session/{id}）。</p>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final ChatHandshakeInterceptor handshakeInterceptor;
    private final ChatChannelInterceptor channelInterceptor;

    public WebSocketConfig(ChatHandshakeInterceptor handshakeInterceptor, ChatChannelInterceptor channelInterceptor) {
        this.handshakeInterceptor = handshakeInterceptor;
        this.channelInterceptor = channelInterceptor;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws/chat")
                .setAllowedOriginPatterns("*")
                .addInterceptors(handshakeInterceptor);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(channelInterceptor);
    }
}
