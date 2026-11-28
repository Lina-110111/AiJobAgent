package com.campus.jobagent.modules.chat.mq;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 聊天消息 Kafka 生产者。只有 broker 返回 acks=all 确认后才向接口返回成功。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMessageProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.chat-topic:chat-message-topic}")
    private String topic;

    @Value("${app.kafka.chat-send-timeout-seconds:20}")
    private long sendTimeoutSeconds;

    public SendReceipt publish(ChatMessage message) {
        if (message.getClientMsgId() == null || message.getClientMsgId().isBlank()) {
            message.setClientMsgId(UUID.randomUUID().toString());
        }
        if (message.getCreateTime() == null) {
            message.setCreateTime(LocalDateTime.now());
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

        try {
            String payload = objectMapper.writeValueAsString(message);
            SendResult<String, String> result = kafkaTemplate.send(
                            topic,
                            String.valueOf(message.getConversationId()),
                            payload)
                    .get(sendTimeoutSeconds, TimeUnit.SECONDS);
            int partition = result.getRecordMetadata().partition();
            long offset = result.getRecordMetadata().offset();
            log.info("聊天消息已持久化到 Kafka conversationId={}, clientMsgId={}, partition={}, offset={}",
                    message.getConversationId(), message.getClientMsgId(), partition, offset);
            return new SendReceipt(topic, partition, offset);
        } catch (Exception e) {
            log.error("聊天消息写入 Kafka 失败 conversationId={}, clientMsgId={}",
                    message.getConversationId(), message.getClientMsgId(), e);
            throw BizException.of(ResultCode.SYSTEM_ERROR, "消息队列暂不可用，请稍后重试");
        }
    }

    public record SendReceipt(String topic, int partition, long offset) {
    }
}
