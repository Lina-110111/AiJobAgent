package com.campus.jobagent.modules.chat.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 聊天消息批量落库。事务在方法返回前提交，调用方随后才能发布 fanout。
 */
@Component
@RequiredArgsConstructor
public class ChatMessageBatchWriter {

    private final ChatMessageMapper messageMapper;
    private final ChatConversationMapper conversationMapper;

    @Transactional(rollbackFor = Exception.class)
    public List<ChatMessage> persist(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        LocalDateTime now = LocalDateTime.now();
        for (ChatMessage message : messages) {
            if (message.getCreateTime() == null) {
                message.setCreateTime(now);
            }
            if (message.getMsgType() == null) {
                message.setMsgType("TEXT");
            }
            if (message.getReadFlag() == null) {
                message.setReadFlag(0);
            }
            if (message.getDeleted() == null) {
                message.setDeleted(0);
            }
            if (message.getClientMsgId() == null || message.getClientMsgId().isBlank()) {
                message.setClientMsgId(UUID.randomUUID().toString());
            }
        }

        messageMapper.insertBatch(messages);

        List<String> clientMsgIds = new ArrayList<>(new LinkedHashSet<>(
                messages.stream().map(ChatMessage::getClientMsgId).toList()));
        List<ChatMessage> persisted = messageMapper.selectList(
                Wrappers.<ChatMessage>lambdaQuery()
                        .in(ChatMessage::getClientMsgId, clientMsgIds)
                        .orderByAsc(ChatMessage::getId));

        // 每个会话只更新一次摘要，取本批次 ID 最大的消息。
        Map<Long, ChatMessage> latestByConversation = new LinkedHashMap<>();
        for (ChatMessage message : persisted) {
            latestByConversation.merge(
                    message.getConversationId(), message,
                    (current, candidate) -> candidate.getId() > current.getId() ? candidate : current);
        }
        for (ChatMessage latest : latestByConversation.values()) {
            conversationMapper.update(null, Wrappers.<ChatConversation>lambdaUpdate()
                    .eq(ChatConversation::getId, latest.getConversationId())
                    .set(ChatConversation::getLastMessage, abbreviate(latest.getContent(), 60))
                    .set(ChatConversation::getLastTime, latest.getCreateTime()));
        }
        return persisted;
    }

    private String abbreviate(String text, int limit) {
        if (text == null) {
            return null;
        }
        String plain = text.replaceAll("\\s+", " ").trim();
        return plain.length() <= limit ? plain : plain.substring(0, limit) + "...";
    }
}
