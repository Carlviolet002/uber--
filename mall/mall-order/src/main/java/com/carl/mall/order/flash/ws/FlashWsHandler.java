package com.carl.mall.order.flash.ws;

import com.carl.mall.common.jwt.JwtProperties;
import com.carl.mall.common.jwt.JwtUtil;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 神抢手 WebSocket 处理器：/ws/flash?token=xxx
 * 网关对 /ws/** 不注入头，token 走查询参数，由本处理器自解析。
 * 连接后按 userId 维护会话推送抢购结果；客户端订阅活动项后推送实时库存。
 */
@Slf4j
@Component
public class FlashWsHandler extends TextWebSocketHandler {

    /** userId -> 会话集合（结果推送） */
    private static final ConcurrentHashMap<Long, Set<WebSocketSession>> USER_SESSIONS = new ConcurrentHashMap<>();
    /** itemId -> 会话集合（库存推送） */
    private static final ConcurrentHashMap<Long, Set<WebSocketSession>> ITEM_SUBS = new ConcurrentHashMap<>();
    private static ObjectMapper MAPPER;

    private final JwtProperties jwtProperties;
    private final FlashInventory inventory;

    public FlashWsHandler(JwtProperties jwtProperties, ObjectMapper objectMapper, FlashInventory inventory) {
        this.jwtProperties = jwtProperties;
        this.inventory = inventory;
        MAPPER = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long userId = parseUserId(session);
        if (userId == null) {
            try {
                session.close(CloseStatus.POLICY_VIOLATION);
            } catch (Exception ignored) {
            }
            return;
        }
        session.getAttributes().put("userId", userId);
        USER_SESSIONS.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
        log.info("[flash-ws] 用户 {} 已连接", userId);
    }

    @Override
    public void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (session.getAttributes().get("userId") == null) {
            return;
        }
        try {
            String payload = message.getPayload();
            Map<String, Object> req = MAPPER.readValue(payload, Map.class);
            if ("sub".equals(String.valueOf(req.get("type")))) {
                Object itemObj = req.get("itemId");
                if (itemObj != null) {
                    Long itemId = Long.parseLong(String.valueOf(itemObj));
                    ITEM_SUBS.computeIfAbsent(itemId, k -> ConcurrentHashMap.newKeySet()).add(session);
                    Set<Long> subs = (Set<Long>) session.getAttributes()
                            .computeIfAbsent("subs", k -> ConcurrentHashMap.newKeySet());
                    subs.add(itemId);
                    // 订阅即推：动静分离后菜单是静态快照，前端必须立刻拿到一次当前库存，
                    // 否则只有新抢购发生时才有推送，用户会一直看到菜单里的旧库存。
                    Long available = inventory.getAvailable(itemId);
                    Map<String, Object> snapshot = new ConcurrentHashMap<>();
                    snapshot.put("itemId", itemId);
                    snapshot.put("stock", available == null ? 0 : available);
                    snapshot.put("snapshot", true);
                    send(Set.of(session), snapshot);
                }
            }
        } catch (Exception e) {
            log.warn("[flash-ws] 解析订阅消息失败: {}", e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = (Long) session.getAttributes().get("userId");
        if (userId != null) {
            Set<WebSocketSession> s = USER_SESSIONS.get(userId);
            if (s != null) {
                s.remove(session);
                if (s.isEmpty()) {
                    USER_SESSIONS.remove(userId);
                }
            }
        }
        Set<Long> subs = (Set<Long>) session.getAttributes().get("subs");
        if (subs != null) {
            for (Long itemId : subs) {
                Set<WebSocketSession> set = ITEM_SUBS.get(itemId);
                if (set != null) {
                    set.remove(session);
                    if (set.isEmpty()) {
                        ITEM_SUBS.remove(itemId);
                    }
                }
            }
        }
    }

    /** 向指定用户全部会话推送结果（跨实例由 Redis pub/sub 桥接调用） */
    public static void pushToUser(Long userId, Map<String, Object> payload) {
        send(USER_SESSIONS.get(userId), payload);
    }

    /** 向订阅了某活动项的会话推送库存变化 */
    public static void pushToItem(Long itemId, Map<String, Object> payload) {
        send(ITEM_SUBS.get(itemId), payload);
    }

    private static void send(Set<WebSocketSession> sessions, Map<String, Object> payload) {
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String json;
        try {
            json = MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            return;
        }
        synchronized (sessions) {
            for (WebSocketSession s : sessions) {
                if (s == null || !s.isOpen()) {
                    continue;
                }
                try {
                    s.sendMessage(new TextMessage(json));
                } catch (Exception ignored) {
                }
            }
        }
    }

    private Long parseUserId(WebSocketSession session) {
        try {
            URI uri = session.getUri();
            if (uri == null || uri.getQuery() == null) {
                return null;
            }
            String token = null;
            for (String pair : uri.getQuery().split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && "token".equals(kv[0])) {
                    token = URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                }
            }
            if (token == null || token.isBlank()) {
                return null;
            }
            Claims claims = JwtUtil.parse(token, jwtProperties.getSecret());
            return JwtUtil.userId(claims);
        } catch (Exception e) {
            log.warn("[flash-ws] token 校验失败: {}", e.getMessage());
            return null;
        }
    }
}
