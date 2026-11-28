package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ConversationVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.CreateConversationRequest;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatConversationMember;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMemberMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.mapper.ChatReadStateMapper;
import com.campus.jobagent.modules.chat.mq.ChatFanoutPublisher;
import com.campus.jobagent.modules.chat.mq.ChatMessageProducer;
import com.campus.jobagent.modules.user.entity.SysUser;
import com.campus.jobagent.modules.user.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ChatConversationMapper conversationMapper;
    @Mock
    private ChatConversationMemberMapper memberMapper;
    @Mock
    private ChatMessageMapper messageMapper;
    @Mock
    private ChatReadStateMapper readStateMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private ChatMessageProducer messageProducer;
    @Mock
    private ChatPresenceService presenceService;
    @Mock
    private ChatFanoutPublisher fanoutPublisher;

    private ChatService chatService;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(
                conversationMapper,
                memberMapper,
                messageMapper,
                readStateMapper,
                userMapper,
                messageProducer,
                presenceService,
                fanoutPublisher);
    }

    @Test
    void createGroupAddsOwnerAndMembers() {
        SysUser member = new SysUser();
        member.setId(2L);
        member.setUsername("student02");
        member.setRealName("李四");
        member.setRoleCode("STUDENT");
        member.setStatus(1);

        when(userMapper.selectList(any())).thenReturn(List.of(member));
        when(conversationMapper.insert(any(ChatConversation.class))).thenAnswer(invocation -> {
            ChatConversation conversation = invocation.getArgument(0);
            conversation.setId(10L);
            return 1;
        });
        when(memberMapper.selectCount(any())).thenReturn(2L);
        when(messageMapper.selectCount(any())).thenReturn(0L);

        ConversationVO result = chatService.create(
                1L,
                new CreateConversationRequest(
                        ChatConversation.TYPE_GROUP, null, "就业交流群", List.of(2L)));

        assertEquals(ChatConversation.TYPE_GROUP, result.type());
        assertEquals(2L, result.memberCount());
        verify(memberMapper, org.mockito.Mockito.times(2))
                .insert(any(ChatConversationMember.class));
    }

    @Test
    void requireMemberRejectsNonGroupMember() {
        ChatConversation group = new ChatConversation();
        group.setId(10L);
        group.setType(ChatConversation.TYPE_GROUP);
        when(conversationMapper.selectById(10L)).thenReturn(group);
        when(memberMapper.selectCount(any())).thenReturn(0L);

        BizException exception = assertThrows(BizException.class,
                () -> chatService.requireMember(99L, 10L));

        assertEquals(ResultCode.FORBIDDEN.getCode(), exception.getCode());
    }

    @Test
    void markReadUpdatesAccountCursorAndPublishesEvent() {
        ChatConversation group = new ChatConversation();
        group.setId(10L);
        group.setType(ChatConversation.TYPE_GROUP);
        ChatMessage latest = new ChatMessage();
        latest.setId(100L);

        when(conversationMapper.selectById(10L)).thenReturn(group);
        when(memberMapper.selectCount(any())).thenReturn(1L);
        when(messageMapper.selectOne(any())).thenReturn(latest);

        chatService.markRead(2L, 10L);

        verify(readStateMapper).upsert(10L, 2L, 100L);
        verify(fanoutPublisher).publishRead(10L, 2L, 100L);
    }
}
