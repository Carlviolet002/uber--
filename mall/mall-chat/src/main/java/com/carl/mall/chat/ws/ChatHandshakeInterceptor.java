package com.carl.mall.chat.ws;

import com.carl.mall.common.jwt.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WS 握手拦截器：从查询参数解析 token（JWT）→ userId；并读取 role / peerId 上下文。
 * 解析结果暂存于会话 attributes，待 STOMP CONNECT 时由 {@link ChatChannelInterceptor} 封装为 Principal。
 */
@Component
public class ChatHandshakeInterceptor implements HandshakeInterceptor {

    @Value("${mall.jwt.secret}")
    private String jwtSecret;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (request instanceof ServletServerHttpRequest servlet) {
            HttpServletRequest req = servlet.getServletRequest();
            String token = req.getParameter("token");
            String role = req.getParameter("role");
            String peerId = req.getParameter("peerId");
            if (token != null) {
                try {
                    Claims claims = JwtUtil.parse(token, jwtSecret);
                    attributes.put("chatUserId", JwtUtil.userId(claims));
                    attributes.put("chatRole", role);
                    if (peerId != null && !peerId.isBlank()) {
                        attributes.put("chatPeerId", Long.parseLong(peerId));
                    }
                } catch (Exception e) {
                    // 无效 token：CONNECT 阶段拦截器会拒绝（Principal 为空）
                }
            }
        }
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无需处理
    }
}
