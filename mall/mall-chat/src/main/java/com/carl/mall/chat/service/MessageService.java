package com.carl.mall.chat.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.carl.mall.chat.entity.ChatMessage;
import com.carl.mall.chat.entity.ChatSessionMember;
import com.carl.mall.chat.mapper.ChatMessageMapper;
import com.carl.mall.chat.mapper.ChatSessionMemberMapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 群聊消息服务：历史分页、按成员游标的未读计数、已读标记。
 * 未读 = 群内 id > 该成员 last_read_message_id 且 发送者不是自己 的消息数。
 */
@Service
public class MessageService {

    private final ChatMessageMapper msgMapper;
    private final ChatSessionMemberMapper memberMapper;

    public MessageService(ChatMessageMapper msgMapper, ChatSessionMemberMapper memberMapper) {
        this.msgMapper = msgMapper;
        this.memberMapper = memberMapper;
    }

    /** 历史消息（倒序分页，返回 oldest-first 便于渲染）。 */
    public List<ChatMessage> history(Long sessionId, Long cursor, int limit) {
        LambdaQueryWrapper<ChatMessage> q = Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getSessionId, sessionId);
        if (cursor != null) {
            q.lt(ChatMessage::getId, cursor);
        }
        q.orderByDesc(ChatMessage::getId);
        if (limit > 0) {
            q.last("LIMIT " + limit);
        }
        List<ChatMessage> list = msgMapper.selectList(q);
        Collections.reverse(list);
        return list;
    }

    /** 群内某成员的未读数（不含自己发的）。 */
    public int unreadFor(Long sessionId, String role, Long identityId) {
        ChatSessionMember m = member(sessionId, role, identityId);
        long cursor = m == null || m.getLastReadMessageId() == null ? 0L : m.getLastReadMessageId();
        LambdaQueryWrapper<ChatMessage> q = Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getSessionId, sessionId)
                .gt(ChatMessage::getId, cursor)
                .ne(ChatMessage::getSenderId, identityId);
        // 同 id 不同角色视为不同人，需额外排除同角色自己发的
        List<ChatMessage> list = msgMapper.selectList(q);
        int n = 0;
        for (ChatMessage msg : list) {
            if (!(role.equals(msg.getSenderRole()) && identityId.equals(msg.getSenderId()))) {
                n++;
            }
        }
        return n;
    }

    /** 标记已读：把成员游标推进到群内当前最大消息 id。 */
    public void markRead(Long sessionId, String role, Long identityId) {
        ChatSessionMember m = member(sessionId, role, identityId);
        if (m == null) {
            return;
        }
        ChatMessage last = msgMapper.selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getSessionId, sessionId)
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT 1"));
        long maxId = last == null ? 0L : last.getId();
        if (m.getLastReadMessageId() == null || m.getLastReadMessageId() < maxId) {
            m.setLastReadMessageId(maxId);
            memberMapper.updateById(m);
        }
    }

    /** 用户所有群的未读总数。 */
    public int totalUnread(String role, Long identityId) {
        List<ChatSessionMember> members = memberMapper.selectList(Wrappers.<ChatSessionMember>lambdaQuery()
                .eq(ChatSessionMember::getRole, role)
                .eq(ChatSessionMember::getIdentityId, identityId));
        int total = 0;
        for (ChatSessionMember m : members) {
            total += unreadFor(m.getSessionId(), role, identityId);
        }
        return total;
    }

    private ChatSessionMember member(Long sessionId, String role, Long identityId) {
        return memberMapper.selectOne(Wrappers.<ChatSessionMember>lambdaQuery()
                .eq(ChatSessionMember::getSessionId, sessionId)
                .eq(ChatSessionMember::getRole, role)
                .eq(ChatSessionMember::getIdentityId, identityId)
                .last("LIMIT 1"));
    }
}
