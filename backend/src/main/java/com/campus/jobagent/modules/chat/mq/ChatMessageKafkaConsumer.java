package com.campus.jobagent.modules.chat.mq;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.campus.jobagent.modules.chat.dto.ChatDtos.MessageVO;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatConversationMember;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMemberMapper;
import com.campus.jobagent.modules.chat.service.ChatAiService;
import com.campus.jobagent.modules.chat.service.ChatMessageBatchWriter;
import com.campus.jobagent.modules.user.entity.SysUser;
import com.campus.jobagent.modules.user.mapper.SysUserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * 聊天 Kafka 批量消费者。
 *
 * <p>批内消息先批量写 MySQL；提交成功后发布 Redis fanout；
 * 两步都成功后才手动提交 Kafka offset。失败时不提交 offset，由容器退避重试。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMessageKafkaConsumer {

    private final ObjectMapper objectMapper;
    private final ChatMessageBatchWriter batchWriter;
    private final ChatConversationMapper conversationMapper;
    private final ChatConversationMemberMapper memberMapper;
    private final SysUserMapper userMapper;
    private final ChatFanoutPublisher fanoutPublisher;
    private final ChatMessageProducer messageProducer;
    private final ChatAiService chatAiService;

    private final ExecutorService aiExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "chat-ai-reply");
        thread.setDaemon(true);
        return thread;
    });

    @KafkaListener(
            topics = "${app.kafka.chat-topic:chat-message-topic}",
            groupId = "${app.kafka.chat-group:job-agent-chat}",
            containerFactory = "chatBatchKafkaListenerContainerFactory")
    public void onBatch(List<ConsumerRecord<String, String>> records, Acknowledgment ack) {
        if (records == null || records.isEmpty()) {
            ack.acknowledge();
            return;
        }

        List<ChatMessage> messages = records.stream()
                .map(this::parse)
                .toList();
        List<ChatMessage> persisted = batchWriter.persist(messages);
        dispatch(persisted);

        // 数据库和实时广播均已成功，最后提交 offset。
        ack.acknowledge();
        log.info("聊天 Kafka batch 已提交，records={}, persisted={}", records.size(), persisted.size());
    }

    @PreDestroy
    public void shutdown() {
        aiExecutor.shutdownNow();
    }

    private ChatMessage parse(ConsumerRecord<String, String> record) {
        try {
            return objectMapper.readValue(record.value(), ChatMessage.class);
        } catch (Exception e) {
            String payload = record.value() == null
                    ? "" : record.value().getBytes(StandardCharsets.UTF_8).length + " bytes";
            throw new IllegalStateException("聊天 Kafka 消息解析失败 offset="
                    + record.offset() + ", payload=" + payload, e);
        }
    }

    private void dispatch(List<ChatMessage> messages) {
        if (messages.isEmpty()) {
            return;
        }
        Map<Long, ChatConversation> conversations = loadConversations(messages);
        Map<Long, String> senderNames = loadSenderNames(messages);
        Map<Long, List<Long>> groupRecipients = loadGroupRecipients(conversations.values());

        for (ChatMessage message : messages) {
            ChatConversation conversation = conversations.get(message.getConversationId());
            if (conversation == null) {
                throw new IllegalStateException("聊天会话不存在 conversationId="
                        + message.getConversationId());
            }
            MessageVO vo = toVO(message,
                    senderNames.getOrDefault(message.getSenderId(), "未知用户"));
            List<Long> recipients = resolveRecipients(message, conversation, groupRecipients);
            if (!fanoutPublisher.publishMessage(vo, recipients)) {
                throw new IllegalStateException(
                        "聊天 Redis fanout 失败，等待 Kafka 重试 messageId=" + message.getId());
            }

            if (conversation.isAi() && message.getSenderId() != ChatMessage.AI_USER_ID) {
                aiExecutor.submit(() -> generateAndPublishAiReply(conversation, message));
            }
        }
    }

    private Map<Long, ChatConversation> loadConversations(List<ChatMessage> messages) {
        Set<Long> conversationIds = messages.stream()
                .map(ChatMessage::getConversationId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return conversationMapper.selectBatchIds(conversationIds).stream()
                .collect(Collectors.toMap(ChatConversation::getId, c -> c));
    }

    private Map<Long, String> loadSenderNames(List<ChatMessage> messages) {
        List<Long> senderIds = messages.stream()
                .map(ChatMessage::getSenderId)
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        Map<Long, String> names = new HashMap<>();
        if (!senderIds.isEmpty()) {
            for (SysUser user : userMapper.selectBatchIds(senderIds)) {
                names.put(user.getId(),
                        user.getRealName() == null ? user.getUsername() : user.getRealName());
            }
        }
        names.put(ChatMessage.AI_USER_ID, "AI 助手");
        return names;
    }

    private Map<Long, List<Long>> loadGroupRecipients(Collection<ChatConversation> conversations) {
        List<Long> groupIds = conversations.stream()
                .filter(ChatConversation::isGroup)
                .map(ChatConversation::getId)
                .toList();
        Map<Long, List<Long>> result = new HashMap<>();
        if (groupIds.isEmpty()) {
            return result;
        }
        List<ChatConversationMember> members = memberMapper.selectList(
                Wrappers.<ChatConversationMember>lambdaQuery()
                        .in(ChatConversationMember::getConversationId, groupIds)
                        .eq(ChatConversationMember::getStatus, 1));
        for (ChatConversationMember member : members) {
            result.computeIfAbsent(member.getConversationId(), key -> new ArrayList<>())
                    .add(member.getUserId());
        }
        return result;
    }

    private List<Long> resolveRecipients(ChatMessage message, ChatConversation conversation,
                                         Map<Long, List<Long>> groupRecipients) {
        if (conversation.isGroup()) {
            return groupRecipients.getOrDefault(conversation.getId(), List.of());
        }
        Set<Long> recipients = new HashSet<>();
        if (message.getSenderId() != null && message.getSenderId() > 0) {
            recipients.add(message.getSenderId());
        }
        if (message.getReceiverId() != null && message.getReceiverId() > 0) {
            recipients.add(message.getReceiverId());
        }
        return new ArrayList<>(recipients);
    }

    private MessageVO toVO(ChatMessage message, String senderName) {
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
                message.getSenderId() == ChatMessage.AI_USER_ID);
    }

    private void generateAndPublishAiReply(ChatConversation conversation, ChatMessage userMessage) {
        try {
            String content = chatAiService.reply(conversation.getType(), userMessage.getContent());
            ChatMessage aiMessage = new ChatMessage();
            aiMessage.setConversationId(conversation.getId());
            aiMessage.setSenderId(ChatMessage.AI_USER_ID);
            aiMessage.setReceiverId(userMessage.getSenderId());
            aiMessage.setContent(content);
            aiMessage.setMsgType("AI");
            aiMessage.setClientMsgId("AI-" + UUID.nameUUIDFromBytes(
                    userMessage.getClientMsgId().getBytes(StandardCharsets.UTF_8)));
            messageProducer.publish(aiMessage);
        } catch (Exception e) {
            log.error("AI 回复生成或发送 Kafka 失败 conversationId={}, sourceMessageId={}",
                    conversation.getId(), userMessage.getId(), e);
        }
    }
}
