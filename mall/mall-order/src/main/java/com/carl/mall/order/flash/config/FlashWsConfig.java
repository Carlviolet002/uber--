package com.carl.mall.order.flash.config;

import com.carl.mall.order.flash.ws.FlashWsHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 注册神抢手 WebSocket 端点 /ws/flash（网关 /ws/** 已转发到 mall-order）
 */
@Configuration
@EnableWebSocket
public class FlashWsConfig implements WebSocketConfigurer {

    private final FlashWsHandler handler;

    public FlashWsConfig(FlashWsHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/flash").setAllowedOrigins("*");
    }
}
