package com.carl.mall.chat.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.carl.mall.chat.client.OrderClient;
import com.carl.mall.chat.client.dto.OrderParticipants;
import com.carl.mall.chat.context.ChatContext;
import com.carl.mall.chat.entity.ChatSession;
import com.carl.mall.chat.entity.ChatSessionMember;
import com.carl.mall.chat.mapper.ChatSessionMapper;
import com.carl.mall.chat.mapper.ChatSessionMemberMapper;
import com.carl.mall.common.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 群聊会话服务：一个订单一个群（USER/SHOP/RIDER 同群）。
 * 会话按 order_id 唯一；成员以 (session_id, role, identity_id) 记录，
 * 调用方必须先是订单参与者，才能进群/建群。
 */
@Slf4j
@Service
public class SessionService {

    private final ChatSessionMapper sessionMapper;
    private final ChatSessionMemberMapper memberMapper;
    private final OrderClient orderClient;

    public SessionService(ChatSessionMapper sessionMapper, ChatSessionMemberMapper memberMapper,
                          OrderClient orderClient) {
        this.sessionMapper = sessionMapper;
        this.memberMapper = memberMapper;
        this.orderClient = orderClient;
    }

    /**
     * 解析/创建订单群，并把调用方加入群成员。
     * 权限：调用方必须是该订单参与者（用户=userId / 商家=shopId / 骑手=riderId，骑手须已接单）。
     */
    public ChatSession ensureSession(String orderNo, ChatContext ctx) {
        OrderParticipants p = requireParticipant(orderNo, ctx);
        ChatSession s = findOrCreate(p);
        addMember(s.getId(), ctx.role(), ctx.identity());
        return s;
    }

    /** 内部调用：骑手接单后自动入群（不校验调用方，直接按角色/身份加入）。 */
    public ChatSession joinOrderGroup(String orderNo, String role, Long identityId) {
        OrderParticipants p = orderClient.participants(orderNo);
        if (p == null || p.getOrderId() == null) {
            throw new BizException("订单不存在");
        }
        ChatSession s = findOrCreate(p);
        addMember(s.getId(), role, identityId);
        return s;
    }

    /** 校验调用方是订单参与者，返回参与者信息。 */
    private OrderParticipants requireParticipant(String orderNo, ChatContext ctx) {
        OrderParticipants p = orderClient.participants(orderNo);
        if (p == null || p.getOrderId() == null) {
            throw new BizException("订单不存在");
        }
        Long callerId = ctx.identity();
        if (callerId == null) {
            throw new BizException("无法识别调用方身份");
        }
        boolean ok = switch (ctx.role()) {
            case "USER" -> callerId.equals(p.getUserId());
            case "SHOP" -> p.getShopId() != null && callerId.equals(p.getShopId());
            case "RIDER" -> p.getRiderId() != null && callerId.equals(p.getRiderId());
            default -> false;
        };
        if (!ok) {
            throw new BizException("RIDER".equals(ctx.role()) ? "骑手未接单，暂不可聊天" : "无权访问该会话");
        }
        return p;
    }

    /** 按 order_id 查群，无则创建（DB 用普通索引，应用层先查后插避免重复）。 */
    private synchronized ChatSession findOrCreate(OrderParticipants p) {
        ChatSession existing = sessionMapper.selectOne(Wrappers.<ChatSession>lambdaQuery()
                .eq(ChatSession::getOrderId, p.getOrderId())
                .orderByAsc(ChatSession::getId)
                .last("LIMIT 1"));
        if (existing != null) {
            return existing;
        }
        ChatSession s = new ChatSession();
        s.setOrderId(p.getOrderId());
        s.setPeerType("GROUP");
        s.setUserId(p.getUserId());
        s.setPeerId(0L);
        sessionMapper.insert(s);
        // 建群即把订单三方都加入：用户、商家、（若已接单）骑手
        addMember(s.getId(), "USER", p.getUserId());
        if (p.getShopId() != null) addMember(s.getId(), "SHOP", p.getShopId());
        if (p.getRiderId() != null) addMember(s.getId(), "RIDER", p.getRiderId());
        return s;
    }

    /** 幂等加入成员。 */
    private void addMember(Long sessionId, String role, Long identityId) {
        if (sessionId == null || role == null || identityId == null) {
            return;
        }
        Long exists = memberMapper.selectCount(Wrappers.<ChatSessionMember>lambdaQuery()
                .eq(ChatSessionMember::getSessionId, sessionId)
                .eq(ChatSessionMember::getRole, role)
                .eq(ChatSessionMember::getIdentityId, identityId));
        if (exists != null && exists > 0) {
            return;
        }
        ChatSessionMember m = new ChatSessionMember();
        m.setSessionId(sessionId);
        m.setRole(role);
        m.setIdentityId(identityId);
        m.setLastReadMessageId(0L);
        memberMapper.insert(m);
    }

    /** 判断身份是否为该群成员。 */
    public boolean isMember(Long sessionId, String role, Long identityId) {
        if (sessionId == null || role == null || identityId == null) {
            return false;
        }
        Long cnt = memberMapper.selectCount(Wrappers.<ChatSessionMember>lambdaQuery()
                .eq(ChatSessionMember::getSessionId, sessionId)
                .eq(ChatSessionMember::getRole, role)
                .eq(ChatSessionMember::getIdentityId, identityId));
        return cnt != null && cnt > 0;
    }

    /** 我的群列表：按成员表查该身份所在的所有会话。 */
    public List<ChatSession> mySessions(ChatContext ctx) {
        List<ChatSessionMember> members = memberMapper.selectList(Wrappers.<ChatSessionMember>lambdaQuery()
                .eq(ChatSessionMember::getRole, ctx.role())
                .eq(ChatSessionMember::getIdentityId, ctx.identity()));
        if (members.isEmpty()) {
            return List.of();
        }
        List<Long> ids = members.stream().map(ChatSessionMember::getSessionId).toList();
        return sessionMapper.selectList(Wrappers.<ChatSession>lambdaQuery()
                .in(ChatSession::getId, ids)
                .orderByDesc(ChatSession::getLastTime));
    }
}
