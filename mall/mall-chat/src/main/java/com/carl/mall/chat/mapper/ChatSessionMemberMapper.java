package com.carl.mall.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.carl.mall.chat.entity.ChatSessionMember;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatSessionMemberMapper extends BaseMapper<ChatSessionMember> {
}
