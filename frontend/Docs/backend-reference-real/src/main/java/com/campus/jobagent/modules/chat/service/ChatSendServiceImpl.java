package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 单条消息写入链路。
 *
 * <p>写事务里只做「分配 seq + 插入消息 + 推进会话游标」，
 * 事件广播刻意放在事务提交之后（见 send() 末尾）：
 * 若在提交前广播，客户端收到事件立刻来拉 delta 会读不到刚写的行，
 * 只能等重连补拉 —— 这是本项目最容易踩的时序坑。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatSendServiceImpl implements ChatSendService {

    private static final int MAX_CONTENT_LENGTH = 2000;

    private final ChatConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatSeqAllocator seqAllocator;
    private final ChatBroadcast.Publisher publisher;
    private final ChatAiReplyService aiReplyService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChatMessage send(Long userId, Long conversationId, String content, String clientMsgId, String deviceId) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "消息内容不能为空");
        }
        if (text.length() > MAX_CONTENT_LENGTH) {
            throw BizException.of(ResultCode.PARAM_INVALID, "消息内容不能超过 " + MAX_CONTENT_LENGTH + " 字");
        }
        ChatConversation conversation = requireConversation(conversationId);
        requireMember(conversationId, userId);

        // 幂等：同一 clientMsgId 重复提交（离线队列重发、前端重试）直接返回原消息
        if (clientMsgId != null && !clientMsgId.isBlank()) {
            ChatMessage exist = messageMapper.selectByClientMsgId(clientMsgId);
            if (exist != null) {
                return exist;
            }
        }

        ChatMessage message = buildMessage(conversation, userId, text, clientMsgId);
        try {
            messageMapper.insert(message);
        } catch (DuplicateKeyException dup) {
            // 两种可能：① clientMsgId 并发重复 → 返回原消息；② seq 重号（Redis 丢数据）→ 对账后重试一次
            if (clientMsgId != null && !clientMsgId.isBlank()) {
                ChatMessage exist = messageMapper.selectByClientMsgId(clientMsgId);
                if (exist != null) {
                    return exist;
                }
            }
            message.setSeq(seqAllocator.realign(conversationId));
            messageMapper.insert(message);
        }

        conversationMapper.advanceLatestSeq(conversationId, message.getSeq());

        // AI 会话：异步生成回复，不阻塞本次请求（AI 超时不能拖垮发送接口）
        if (Boolean.TRUE.equals(conversation.getAi())) {
            aiReplyService.replyAsync(conversation, message);
        } else {
            // 广播目标 = 除自己以外的全部成员；必须等事务提交后再推，
            // 否则客户端收到事件立刻 delta 会读不到刚插入的行。
            registerBroadcastAfterCommit(conversation, message, userId, deviceId);
        }
        return message;
    }

    private void registerBroadcastAfterCommit(ChatConversation conversation, ChatMessage message,
                                              Long senderId, String deviceId) {
        List<Long> members = conversationMapper.selectMemberIds(conversation.getId());
        List<Long> targets = members.stream().filter(id -> !id.equals(senderId)).toList();
        boolean inline = members.size() <= ChatBroadcast.INLINE_MEMBER_THRESHOLD;
        Runnable doPublish = () -> publisher.publish(
                ChatBroadcast.ChatSyncEvent.messageNew(
                        conversation.getId(), message.getSeq(), deviceId, inline ? message : null),
                targets, inline);

        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            doPublish.run();
                        }
                    });
        } else {
            doPublish.run();
        }
    }

    private ChatMessage buildMessage(ChatConversation conversation, Long userId, String text, String clientMsgId) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setSeq(seqAllocator.next(conversation.getId()));
        message.setSenderId(userId);
        message.setSenderName(currentUserName(userId));
        message.setReceiverId(resolveReceiverId(conversation, userId));
        message.setContent(text);
        message.setMsgType("TEXT");
        message.setClientMsgId(clientMsgId == null || clientMsgId.isBlank() ? null : clientMsgId);
        message.setAi(false);
        return message;
    }

    /** DIRECT 会话的 receiverId 是对方；AI / 群会话固定 0（读扩散下该字段仅冗余展示用） */
    private Long resolveReceiverId(ChatConversation conversation, Long senderId) {
        if (Boolean.TRUE.equals(conversation.getAi())) {
            return 0L;
        }
        return conversationMapper.selectMemberIds(conversation.getId()).stream()
                .filter(id -> !id.equals(senderId))
                .findFirst()
                .orElse(0L);
    }

    private String currentUserName(Long userId) {
        com.campus.jobagent.security.LoginUser loginUser =
                com.campus.jobagent.common.util.SecurityUtils.getLoginUser();
        return loginUser.getRealName() != null ? loginUser.getRealName() : loginUser.getUsername();
    }

    private ChatConversation requireConversation(Long conversationId) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    private void requireMember(Long conversationId, Long userId) {
        if (conversationMapper.existsMember(conversationId, userId) == 0) {
            throw BizException.of(ResultCode.FORBIDDEN, "你不是该会话成员");
        }
    }
}
