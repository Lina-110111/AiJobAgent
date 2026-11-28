package com.campus.jobagent.modules.chat.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.chat.dto.ChatDtos.AddMembersRequest;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ChatStatsVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ContactVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ConversationVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.CreateConversationRequest;
import com.campus.jobagent.modules.chat.dto.ChatDtos.GroupMemberVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.MessageVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.SendMessageRequest;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatConversationMember;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.entity.ChatReadState;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMemberMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.mapper.ChatReadStateMapper;
import com.campus.jobagent.modules.chat.mq.ChatFanoutPublisher;
import com.campus.jobagent.modules.chat.mq.ChatMessageProducer;
import com.campus.jobagent.modules.user.entity.SysUser;
import com.campus.jobagent.modules.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 聊天业务：会话管理、历史消息、发送消息（入队）、已读标记、在线统计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final int MAX_CONTENT_LENGTH = 2000;

    private static final int MAX_PAGE_SIZE = 100;

    private final ChatConversationMapper conversationMapper;
    private final ChatConversationMemberMapper memberMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatReadStateMapper readStateMapper;
    private final SysUserMapper userMapper;
    private final ChatMessageProducer messageProducer;
    private final ChatPresenceService presenceService;
    private final ChatFanoutPublisher fanoutPublisher;

    /** 我的会话列表（按最后消息时间倒序）。 */
    public List<ConversationVO> list(Long userId) {
        Map<Long, ChatConversation> conversations = new LinkedHashMap<>();
        for (ChatConversation conversation : conversationMapper.selectList(
                Wrappers.<ChatConversation>lambdaQuery()
                        .and(w -> w.eq(ChatConversation::getParticipantAId, userId)
                                .or().eq(ChatConversation::getParticipantBId, userId))
                        .orderByDesc(ChatConversation::getLastTime)
                        .orderByDesc(ChatConversation::getId))) {
            conversations.put(conversation.getId(), conversation);
        }

        List<Long> groupIds = memberMapper.selectList(
                        Wrappers.<ChatConversationMember>lambdaQuery()
                                .eq(ChatConversationMember::getUserId, userId)
                                .eq(ChatConversationMember::getStatus, 1))
                .stream()
                .map(ChatConversationMember::getConversationId)
                .distinct()
                .toList();
        if (!groupIds.isEmpty()) {
            for (ChatConversation conversation : conversationMapper.selectBatchIds(groupIds)) {
                if (conversation.isGroup()) {
                    conversations.put(conversation.getId(), conversation);
                }
            }
        }

        return conversations.values().stream()
                .sorted(Comparator
                        .comparing(ChatConversation::getLastTime,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(ChatConversation::getId,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .map(conversation -> toVO(conversation, userId))
                .toList();
    }

    /** 新建或复用会话：DIRECT 需要 peerId；AI 会话每人固定一个。 */
    @Transactional(rollbackFor = Exception.class)
    public ConversationVO create(Long userId, CreateConversationRequest request) {
        if (request == null || !StringUtils.hasText(request.type())) {
            throw BizException.of(ResultCode.PARAM_INVALID, "会话类型不能为空");
        }
        String type = request.type().trim().toUpperCase();
        if (ChatConversation.TYPE_GROUP.equals(type)) {
            return createGroup(userId, request);
        }
        String key;
        long participantB = 0L;
        String title;

        if (ChatConversation.TYPE_DIRECT.equals(type)) {
            Long peerId = request.peerId();
            if (peerId == null || peerId <= 0) {
                throw BizException.of(ResultCode.PARAM_INVALID, "一对一聊天需要选择联系人");
            }
            if (peerId.equals(userId)) {
                throw BizException.of(ResultCode.PARAM_INVALID, "不能和自己聊天");
            }
            SysUser peer = userMapper.selectById(peerId);
            if (peer == null) {
                throw BizException.of(ResultCode.USER_NOT_FOUND);
            }
            key = "DIRECT:" + Math.min(userId, peerId) + ":" + Math.max(userId, peerId);
            participantB = peerId;
            title = peer.getRealName() == null ? peer.getUsername() : peer.getRealName();
        } else if (ChatConversation.TYPE_AI_INTERVIEW.equals(type)
                || ChatConversation.TYPE_POLICY_QA.equals(type)) {
            key = type + ":" + userId;
            title = ChatConversation.TYPE_AI_INTERVIEW.equals(type) ? "AI 面试训练" : "政策问答助手";
        } else {
            throw BizException.of(ResultCode.PARAM_INVALID, "不支持的会话类型：" + type);
        }

        ChatConversation existing = conversationMapper.selectOne(
                Wrappers.<ChatConversation>lambdaQuery()
                        .eq(ChatConversation::getConversationKey, key)
                        .last("limit 1"));
        if (existing != null) {
            return toVO(existing, userId);
        }

        ChatConversation conversation = new ChatConversation();
        conversation.setConversationKey(key);
        conversation.setType(type);
        conversation.setParticipantAId(userId);
        conversation.setParticipantBId(participantB);
        conversation.setTitle(title);
        conversation.setLastTime(LocalDateTime.now());
        conversation.setDeleted(0);
        conversationMapper.insert(conversation);
        return toVO(conversation, userId);
    }

    private ConversationVO createGroup(Long userId, CreateConversationRequest request) {
        String title = request.title() == null ? "" : request.title().trim();
        if (title.isEmpty()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "群名称不能为空");
        }
        if (title.length() > 64) {
            throw BizException.of(ResultCode.PARAM_INVALID, "群名称不能超过 64 个字符");
        }

        List<Long> memberIds = normalizeUserIds(request.memberIds(), userId);
        if (memberIds.size() + 1 > 100) {
            throw BizException.of(ResultCode.PARAM_INVALID, "群成员不能超过 100 人");
        }
        if (!memberIds.isEmpty()) {
            List<SysUser> users = userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                    .in(SysUser::getId, memberIds)
                    .eq(SysUser::getStatus, 1));
            if (users.size() != memberIds.size()) {
                throw BizException.of(ResultCode.PARAM_INVALID, "群成员中存在无效或已停用用户");
            }
        }

        ChatConversation conversation = new ChatConversation();
        conversation.setConversationKey("GROUP:" + UUID.randomUUID());
        conversation.setType(ChatConversation.TYPE_GROUP);
        conversation.setParticipantAId(userId);
        conversation.setParticipantBId(0L);
        conversation.setTitle(title);
        conversation.setLastTime(LocalDateTime.now());
        conversation.setDeleted(0);
        conversationMapper.insert(conversation);

        insertMember(conversation.getId(), userId, ChatConversationMember.ROLE_OWNER);
        for (Long memberId : memberIds) {
            insertMember(conversation.getId(), memberId, ChatConversationMember.ROLE_MEMBER);
        }
        return toVO(conversation, userId);
    }

    /**
     * 历史消息。
     *
     * <p>首次进入：不传游标，返回最近 size 条（升序）；
     * 上滑加载更多：传 beforeId；
     * 断线重连补拉：传 afterId（只取比它新的消息）。
     */
    public List<MessageVO> messages(Long userId, Long conversationId, Long beforeId, Long afterId, int size) {
        ChatConversation conversation = requireMember(userId, conversationId);
        int limit = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        var wrapper = Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getConversationId, conversationId);
        if (afterId != null) {
            wrapper.gt(ChatMessage::getId, afterId).orderByAsc(ChatMessage::getId);
        } else if (beforeId != null) {
            wrapper.lt(ChatMessage::getId, beforeId).orderByDesc(ChatMessage::getId);
        } else {
            wrapper.orderByDesc(ChatMessage::getId);
        }
        wrapper.last("limit " + limit);

        List<ChatMessage> messages = messageMapper.selectList(wrapper);
        if (afterId == null) {
            Collections.reverse(messages);
        }
        return toMessageVOs(messages, conversation);
    }

    /** 发送消息：校验 + 入队，立即返回；真正的落库与推送由消费者完成。 */
    public Map<String, Object> send(Long userId, Long conversationId, SendMessageRequest request) {
        ChatConversation conversation = requireMember(userId, conversationId);
        String content = request == null ? null : request.content();
        if (!StringUtils.hasText(content)) {
            throw BizException.of(ResultCode.PARAM_INVALID, "消息内容不能为空");
        }
        content = content.trim();
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw BizException.of(ResultCode.PARAM_INVALID, "消息内容不能超过 " + MAX_CONTENT_LENGTH + " 字");
        }

        Long receiverId = conversation.isAi()
                ? ChatMessage.AI_USER_ID
                : (conversation.isGroup()
                    ? 0L
                    : (conversation.getParticipantAId().equals(userId)
                        ? conversation.getParticipantBId() : conversation.getParticipantAId()));

        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setSenderId(userId);
        message.setReceiverId(receiverId);
        message.setContent(content);
        message.setMsgType("TEXT");
        String clientMsgId = StringUtils.hasText(request.clientMsgId())
                ? request.clientMsgId().trim() : UUID.randomUUID().toString();
        if (clientMsgId.length() > 64) {
            throw BizException.of(ResultCode.PARAM_INVALID, "clientMsgId 不能超过 64 个字符");
        }
        message.setClientMsgId(clientMsgId);
        message.setReadFlag(0);
        message.setCreateTime(LocalDateTime.now());
        message.setDeleted(0);
        ChatMessageProducer.SendReceipt receipt = messageProducer.publish(message);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("conversationId", conversationId);
        result.put("clientMsgId", message.getClientMsgId());
        result.put("status", "QUEUED");
        result.put("queueSize", 0);
        result.put("topic", receipt.topic());
        result.put("partition", receipt.partition());
        result.put("offset", receipt.offset());
        return result;
    }

    /** 标记会话已读。 */
    @Transactional(rollbackFor = Exception.class)
    public void markRead(Long userId, Long conversationId) {
        ChatConversation conversation = requireMember(userId, conversationId);
        ChatMessage latest = messageMapper.selectOne(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getConversationId, conversationId)
                .orderByDesc(ChatMessage::getId)
                .last("limit 1"));
        long lastReadMessageId = latest == null || latest.getId() == null ? 0L : latest.getId();
        readStateMapper.upsert(conversationId, userId, lastReadMessageId);

        if (!conversation.isGroup()) {
            messageMapper.update(null, Wrappers.<ChatMessage>lambdaUpdate()
                    .eq(ChatMessage::getConversationId, conversationId)
                    .eq(ChatMessage::getReceiverId, userId)
                    .eq(ChatMessage::getReadFlag, 0)
                    .set(ChatMessage::getReadFlag, 1));
        }
        fanoutPublisher.publishRead(conversationId, userId, lastReadMessageId);
    }

    /** 查看群成员。 */
    public List<GroupMemberVO> members(Long userId, Long conversationId) {
        ChatConversation conversation = requireMember(userId, conversationId);
        if (!conversation.isGroup()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "仅群聊支持成员列表");
        }
        List<ChatConversationMember> members = memberMapper.selectList(
                Wrappers.<ChatConversationMember>lambdaQuery()
                        .eq(ChatConversationMember::getConversationId, conversationId)
                        .eq(ChatConversationMember::getStatus, 1)
                        .orderByAsc(ChatConversationMember::getJoinedAt));
        List<Long> userIds = members.stream().map(ChatConversationMember::getUserId).toList();
        Map<Long, SysUser> users = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (SysUser user : userMapper.selectBatchIds(userIds)) {
                users.put(user.getId(), user);
            }
        }
        return members.stream().map(member -> {
            SysUser user = users.get(member.getUserId());
            return new GroupMemberVO(
                    member.getUserId(),
                    user == null ? "" : user.getUsername(),
                    user == null ? "未知用户" : user.getRealName(),
                    user == null ? "" : user.getRoleCode(),
                    member.getMemberRole());
        }).toList();
    }

    /** 群主添加成员。 */
    @Transactional(rollbackFor = Exception.class)
    public List<GroupMemberVO> addMembers(Long userId, Long conversationId,
                                          AddMembersRequest request) {
        ChatConversation conversation = requireGroupOwner(userId, conversationId);
        List<Long> userIds = normalizeUserIds(
                request == null ? null : request.userIds(), conversation.getParticipantAId());
        if (userIds.isEmpty()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "请选择要添加的成员");
        }
        List<ChatConversationMember> existingMembers = memberMapper.selectList(
                Wrappers.<ChatConversationMember>lambdaQuery()
                        .eq(ChatConversationMember::getConversationId, conversationId)
                        .in(ChatConversationMember::getUserId, userIds)
                        .eq(ChatConversationMember::getStatus, 1));
        Set<Long> activeIds = existingMembers.stream()
                .map(ChatConversationMember::getUserId)
                .collect(Collectors.toSet());
        List<Long> pendingIds = userIds.stream()
                .filter(memberId -> !activeIds.contains(memberId))
                .toList();
        if (pendingIds.isEmpty()) {
            return members(userId, conversationId);
        }
        long currentCount = memberMapper.selectCount(Wrappers.<ChatConversationMember>lambdaQuery()
                .eq(ChatConversationMember::getConversationId, conversationId)
                .eq(ChatConversationMember::getStatus, 1));
        if (currentCount + pendingIds.size() > 100) {
            throw BizException.of(ResultCode.PARAM_INVALID, "群成员不能超过 100 人");
        }
        if (userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .in(SysUser::getId, pendingIds)
                .eq(SysUser::getStatus, 1)) != pendingIds.size()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "群成员中存在无效或已停用用户");
        }

        for (Long memberId : pendingIds) {
            ChatConversationMember existing = memberMapper.selectOne(
                    Wrappers.<ChatConversationMember>lambdaQuery()
                            .eq(ChatConversationMember::getConversationId, conversationId)
                            .eq(ChatConversationMember::getUserId, memberId)
                            .last("limit 1"));
            if (existing == null) {
                insertMember(conversationId, memberId, ChatConversationMember.ROLE_MEMBER);
            } else if (existing.getStatus() == null || existing.getStatus() != 1) {
                existing.setStatus(1);
                existing.setJoinedAt(LocalDateTime.now());
                memberMapper.updateById(existing);
            }
        }
        return members(userId, conversationId);
    }

    /** 群主移除成员。 */
    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long userId, Long conversationId, Long targetUserId) {
        ChatConversation conversation = requireGroupOwner(userId, conversationId);
        if (targetUserId == null || targetUserId.equals(conversation.getParticipantAId())) {
            throw BizException.of(ResultCode.PARAM_INVALID, "不能移除群主");
        }
        ChatConversationMember member = memberMapper.selectOne(
                Wrappers.<ChatConversationMember>lambdaQuery()
                        .eq(ChatConversationMember::getConversationId, conversationId)
                        .eq(ChatConversationMember::getUserId, targetUserId)
                        .eq(ChatConversationMember::getStatus, 1)
                        .last("limit 1"));
        if (member == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "群成员不存在");
        }
        if (member.isOwner()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "不能移除群主");
        }
        member.setStatus(0);
        memberMapper.updateById(member);
    }

    /** 联系人：当前可发起一对一聊天的辅导员。 */
    public List<ContactVO> contacts(Long userId) {
        List<SysUser> counselors = userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRoleCode, "COUNSELOR")
                .eq(SysUser::getStatus, 1)
                .orderByAsc(SysUser::getId)
                .last("limit 20"));
        List<ContactVO> contacts = new ArrayList<>();
        for (SysUser user : counselors) {
            if (user.getId().equals(userId)) {
                continue;
            }
            contacts.add(new ContactVO(
                    user.getId(),
                    user.getRealName() == null ? user.getUsername() : user.getRealName(),
                    user.getRoleCode(),
                    presenceService.isOnline(user.getId())));
        }
        return contacts;
    }

    /** 实时通讯统计（在线人数 / 会话数 / 消息数），供聊天页与数据看板复用。 */
    public ChatStatsVO stats() {
        List<Long> onlineIds = presenceService.onlineUserIds();
        List<Map<String, Object>> onlineUsers = new ArrayList<>();
        for (Long id : onlineIds.subList(0, Math.min(onlineIds.size(), 20))) {
            SysUser user = userMapper.selectById(id);
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("userId", id);
            item.put("name", user == null ? "未知用户"
                    : (user.getRealName() == null ? user.getUsername() : user.getRealName()));
            item.put("role", user == null ? "" : user.getRoleCode());
            onlineUsers.add(item);
        }
        long conversationCount = conversationMapper.selectCount(null);
        long messageCount = messageMapper.selectCount(null);
        return new ChatStatsVO(onlineIds.size(), conversationCount, messageCount, onlineUsers);
    }

    /** 校验当前用户是否属于该会话，返回会话对象。 */
    public ChatConversation requireMember(Long userId, Long conversationId) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "会话不存在");
        }
        boolean member;
        if (conversation.isGroup()) {
            member = memberMapper.selectCount(Wrappers.<ChatConversationMember>lambdaQuery()
                    .eq(ChatConversationMember::getConversationId, conversationId)
                    .eq(ChatConversationMember::getUserId, userId)
                    .eq(ChatConversationMember::getStatus, 1)) > 0;
        } else {
            member = userId.equals(conversation.getParticipantAId())
                    || userId.equals(conversation.getParticipantBId());
        }
        if (!member) {
            throw BizException.of(ResultCode.FORBIDDEN);
        }
        return conversation;
    }

    private ChatConversation requireGroupOwner(Long userId, Long conversationId) {
        ChatConversation conversation = requireMember(userId, conversationId);
        if (!conversation.isGroup()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "仅群聊支持成员管理");
        }
        ChatConversationMember self = memberMapper.selectOne(
                Wrappers.<ChatConversationMember>lambdaQuery()
                        .eq(ChatConversationMember::getConversationId, conversationId)
                        .eq(ChatConversationMember::getUserId, userId)
                        .eq(ChatConversationMember::getStatus, 1)
                        .last("limit 1"));
        if (self == null || !self.isOwner()) {
            throw BizException.of(ResultCode.FORBIDDEN, "只有群主可以管理成员");
        }
        return conversation;
    }

    private void insertMember(Long conversationId, Long userId, String role) {
        ChatConversationMember member = new ChatConversationMember();
        member.setConversationId(conversationId);
        member.setUserId(userId);
        member.setMemberRole(role);
        member.setJoinedAt(LocalDateTime.now());
        member.setStatus(1);
        memberMapper.insert(member);
    }

    private List<Long> normalizeUserIds(List<Long> userIds, Long excludeUserId) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long userId : userIds) {
            if (userId != null && userId > 0 && !userId.equals(excludeUserId)) {
                unique.add(userId);
            }
        }
        return new ArrayList<>(unique);
    }

    private ConversationVO toVO(ChatConversation conversation, Long userId) {
        Long peerId;
        String peerName;
        String peerRole;
        boolean online;
        long memberCount;
        if (conversation.isGroup()) {
            peerId = 0L;
            peerName = conversation.getTitle();
            peerRole = ChatConversation.TYPE_GROUP;
            online = false;
            memberCount = memberMapper.selectCount(Wrappers.<ChatConversationMember>lambdaQuery()
                    .eq(ChatConversationMember::getConversationId, conversation.getId())
                    .eq(ChatConversationMember::getStatus, 1));
        } else if (conversation.isAi()) {
            peerId = ChatMessage.AI_USER_ID;
            peerName = conversation.getTitle();
            peerRole = "AI";
            online = true;
            memberCount = 1L;
        } else {
            peerId = conversation.getParticipantAId().equals(userId)
                    ? conversation.getParticipantBId() : conversation.getParticipantAId();
            peerName = conversation.getTitle();
            peerRole = null;
            SysUser peer = userMapper.selectById(peerId);
            if (peer != null) {
                peerName = peer.getRealName() == null ? peer.getUsername() : peer.getRealName();
                peerRole = peer.getRoleCode();
            }
            online = presenceService.isOnline(peerId);
            memberCount = 2L;
        }

        ChatReadState readState = readStateMapper.selectOne(
                Wrappers.<ChatReadState>lambdaQuery()
                        .eq(ChatReadState::getConversationId, conversation.getId())
                        .eq(ChatReadState::getUserId, userId)
                        .last("limit 1"));
        long lastReadMessageId = readState == null || readState.getLastReadMessageId() == null
                ? 0L : readState.getLastReadMessageId();
        long unread = messageMapper.selectCount(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getConversationId, conversation.getId())
                .gt(ChatMessage::getId, lastReadMessageId)
                .ne(ChatMessage::getSenderId, userId));

        return new ConversationVO(
                conversation.getId(),
                conversation.getType(),
                conversation.getTitle(),
                peerId,
                peerName,
                peerRole,
                online,
                conversation.isAi(),
                conversation.getLastMessage(),
                conversation.getLastTime(),
                unread,
                memberCount);
    }

    private List<MessageVO> toMessageVOs(List<ChatMessage> messages, ChatConversation conversation) {
        Map<Long, String> names = new HashMap<>();
        List<Long> senderIds = messages.stream()
                .map(ChatMessage::getSenderId)
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        if (!senderIds.isEmpty()) {
            for (SysUser user : userMapper.selectBatchIds(senderIds)) {
                names.put(user.getId(), user.getRealName() == null ? user.getUsername() : user.getRealName());
            }
        }
        List<MessageVO> result = new ArrayList<>(messages.size());
        for (ChatMessage message : messages) {
            boolean ai = message.getSenderId() == ChatMessage.AI_USER_ID;
            result.add(toMessageVO(message, ai ? "AI 助手" : names.getOrDefault(message.getSenderId(), "未知用户"), ai));
        }
        return result;
    }

    private MessageVO toMessageVO(ChatMessage message, String senderName, boolean ai) {
        return new MessageVO(
                message.getId(),
                message.getConversationId(),
                message.getSenderId(),
                senderName,
                message.getReceiverId(),
                message.getContent(),
                message.getMsgType(),
                message.getClientMsgId(),
                message.getCreateTime(),
                ai);
    }
}
