package com.carl.mall.chat.controller;

import com.carl.mall.chat.client.OrderClient;
import com.carl.mall.chat.client.ShopClient;
import com.carl.mall.chat.client.dto.OrderParticipants;
import com.carl.mall.chat.context.ChatContext;
import com.carl.mall.chat.dto.ChatSendDTO;
import com.carl.mall.chat.dto.EnsureSessionDTO;
import com.carl.mall.chat.dto.JoinGroupDTO;
import com.carl.mall.chat.entity.ChatMessage;
import com.carl.mall.chat.entity.ChatSession;
import com.carl.mall.chat.mapper.ChatMessageMapper;
import com.carl.mall.chat.mapper.ChatSessionMapper;
import com.carl.mall.chat.service.MessageService;
import com.carl.mall.chat.service.SessionService;
import com.carl.mall.chat.vo.ChatMessageVO;
import com.carl.mall.chat.vo.SessionVO;
import com.carl.mall.chat.ws.ChatPrincipal;
import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 订单群聊控制器（一单一群，USER/SHOP/RIDER 同群）。
 * REST 身份取自网关注入的 X-User-Id；STOMP 身份取自握手 Principal。
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class ChatController {

    private final SessionService sessionService;
    private final MessageService messageService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper msgMapper;
    private final OrderClient orderClient;
    private final ShopClient shopClient;

    private ChatContext ctxFromRequest(String role, Long peerId, HttpServletRequest request) {
        String uid = request.getHeader(CommonConstant.HEADER_USER_ID);
        if (uid == null || uid.isBlank()) {
            throw new BizException("未登录");
        }
        return new ChatContext(Long.parseLong(uid), role, peerId);
    }

    /** 解析/创建订单群（带参与者权限校验），并把调用方加入群。 */
    @PostMapping("/chat/session/ensure")
    public Result<SessionVO> ensure(@Valid @RequestBody EnsureSessionDTO dto, HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(dto.getRole(), dto.getPeerId(), request);
        ChatSession s = sessionService.ensureSession(dto.getOrderNo(), ctx);
        OrderParticipants p = orderClient.participants(dto.getOrderNo());
        return Result.ok(toSessionVO(s, dto.getOrderNo(),
                p == null ? null : shopClient.shopName(p.getShopId()),
                messageService.unreadFor(s.getId(), ctx.role(), ctx.identity())));
    }

    /** 我的群列表（含每条未读）。 */
    @GetMapping("/chat/sessions")
    public Result<List<SessionVO>> sessions(@RequestParam String role,
                                            @RequestParam(required = false) Long peerId,
                                            HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(role, peerId, request);
        List<SessionVO> vos = sessionService.mySessions(ctx).stream()
                .map(s -> {
                    // 列表标题数据源：订单号 + 店铺名（orderNo/shopName 回填，供前端按角色展示）
                    OrderParticipants p = orderClient.participantsById(s.getOrderId());
                    String shopName = p == null ? null : shopClient.shopName(p.getShopId());
                    return toSessionVO(s, p == null ? null : p.getOrderNo(), shopName,
                            messageService.unreadFor(s.getId(), ctx.role(), ctx.identity()));
                })
                .collect(Collectors.toList());
        return Result.ok(vos);
    }

    /**
     * 会话详情（聊天室标题用）：返回订单号 + 店铺名。
     * 用户端/骑手端显示店铺名，商家端显示订单号；拿不到时前端回退。
     */
    @GetMapping("/chat/session/{sessionId}/info")
    public Result<Map<String, Object>> sessionInfo(@PathVariable Long sessionId,
                                                   @RequestParam String role,
                                                   @RequestParam(required = false) Long peerId,
                                                   HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(role, peerId, request);
        requireMember(sessionId, ctx);
        ChatSession session = sessionMapper.selectById(sessionId);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("sessionId", sessionId);
        OrderParticipants p = session == null ? null : orderClient.participantsById(session.getOrderId());
        info.put("orderNo", p == null ? null : p.getOrderNo());
        info.put("shopId", p == null ? null : p.getShopId());
        info.put("shopName", p == null ? null : shopClient.shopName(p.getShopId()));
        return Result.ok(info);
    }

    /** 群历史消息（cursor 之前 limit 条，oldest-first）。 */
    @GetMapping("/chat/session/{sessionId}/messages")
    public Result<List<ChatMessageVO>> messages(@PathVariable Long sessionId,
                                                @RequestParam(required = false) Long cursor,
                                                @RequestParam(defaultValue = "30") int limit,
                                                @RequestParam String role,
                                                @RequestParam(required = false) Long peerId,
                                                HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(role, peerId, request);
        requireMember(sessionId, ctx);
        List<ChatMessageVO> vos = messageService.history(sessionId, cursor, limit).stream()
                .map(this::toVO)
                .collect(Collectors.toList());
        return Result.ok(vos);
    }

    /** 进群：批量标记已读（推进该成员游标）。 */
    @PostMapping("/chat/session/{sessionId}/read-all")
    public Result<Void> readAll(@PathVariable Long sessionId,
                                @RequestParam String role,
                                @RequestParam(required = false) Long peerId,
                                HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(role, peerId, request);
        requireMember(sessionId, ctx);
        messageService.markRead(sessionId, ctx.role(), ctx.identity());
        return Result.ok();
    }

    /** 我的总未读。 */
    @GetMapping("/chat/unread")
    public Result<Integer> unread(@RequestParam String role,
                                  @RequestParam(required = false) Long peerId,
                                  HttpServletRequest request) {
        ChatContext ctx = ctxFromRequest(role, peerId, request);
        return Result.ok(messageService.totalUnread(ctx.role(), ctx.identity()));
    }

    /** STOMP 实时发送：/app/chat/send（群内所有订阅者都会收到广播）。 */
    @MessageMapping("/chat/send")
    public void send(ChatSendDTO dto, Principal principal) {
        if (!(principal instanceof ChatPrincipal cp)) {
            throw new BizException("未登录");
        }
        ChatSession session = sessionMapper.selectById(dto.getSessionId());
        if (session == null) {
            throw new BizException("会话不存在");
        }
        if (!sessionService.isMember(session.getId(), cp.getRole(), cp.identity())) {
            throw new BizException("无权在该群发言");
        }

        ChatMessage msg = new ChatMessage();
        msg.setSessionId(session.getId());
        msg.setSenderId(cp.identity());
        msg.setSenderRole(cp.getRole());
        msg.setReceiverId(0L);
        msg.setMsgType(dto.getMsgType() == null ? "TEXT" : dto.getMsgType());
        msg.setContent(dto.getContent());
        msg.setIsRead(0);
        msgMapper.insert(msg);

        session.setLastMsg(dto.getContent());
        session.setLastTime(msg.getCreateTime());
        sessionMapper.updateById(session);

        messagingTemplate.convertAndSend("/topic/session/" + session.getId(), toVO(msg));
    }

    /**
     * 内部接口：骑手接单后自动加入订单群。
     * 由 mall-order 通过 RestClient 直连调用（不经网关、无需 JWT）。
     */
    @PostMapping("/internal/chat/group/join")
    public Result<SessionVO> joinGroup(@Valid @RequestBody JoinGroupDTO dto) {
        ChatSession s = sessionService.joinOrderGroup(dto.getOrderNo(), dto.getRole(), dto.getIdentityId());
        return Result.ok(toSessionVO(s, dto.getOrderNo(), null, 0));
    }

    private void requireMember(Long sessionId, ChatContext ctx) {
        ChatSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BizException("会话不存在");
        }
        if (!sessionService.isMember(sessionId, ctx.role(), ctx.identity())) {
            throw new BizException("无权访问该群聊");
        }
    }

    @MessageExceptionHandler(BizException.class)
    @SendToUser("/queue/errors")
    public Result<Void> onWsBizException(BizException e) {
        return Result.fail(e.getMessage());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public Result<Void> onWsException(Exception e) {
        log.warn("STOMP 群聊消息处理失败: {}", e.getMessage());
        return Result.fail("消息发送失败，请重试");
    }

    private SessionVO toSessionVO(ChatSession s, String orderNo, String shopName, int unread) {
        SessionVO v = new SessionVO();
        v.setSessionId(s.getId());
        v.setOrderNo(orderNo);
        v.setShopName(shopName);
        v.setPeerType("GROUP");
        v.setPeerId(0L);
        v.setLastMsg(s.getLastMsg());
        v.setLastTime(s.getLastTime());
        v.setUnread(unread);
        return v;
    }

    private ChatMessageVO toVO(ChatMessage m) {
        ChatMessageVO v = new ChatMessageVO();
        v.setId(m.getId());
        v.setSessionId(m.getSessionId());
        v.setSenderId(m.getSenderId());
        v.setSenderRole(m.getSenderRole());
        v.setMsgType(m.getMsgType());
        v.setContent(m.getContent());
        v.setRead(m.getIsRead());
        v.setCreateTime(m.getCreateTime());
        return v;
    }
}
