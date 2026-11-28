package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.entity.ChatConversationMember;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatConversationMemberMapper extends BaseMapper<ChatConversationMember> {
}
