package com.campus.jobagent.modules.chat.mq;

import com.campus.jobagent.modules.chat.dto.ChatDtos.ChatReadEventVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 每个后端实例都会收到 fanout 事件，并只推送连接在本实例上的用户 session。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatFanoutListener implements MessageListener {

    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            ChatFanoutEvent event = objectMapper.readValue(payload, ChatFanoutEvent.class);
            if (ChatFanoutEvent.MESSAGE_CREATED.equals(event.eventType())
                    && event.message() != null && event.recipientIds() != null) {
                for (Long userId : event.recipientIds()) {
                    if (userId != null && userId > 0) {
                        messagingTemplate.convertAndSendToUser(
                                String.valueOf(userId), "/queue/chat", event.message());
                    }
                }
                return;
            }
            if (ChatFanoutEvent.MESSAGE_READ.equals(event.eventType()) && event.userId() != null) {
                ChatReadEventVO readEvent = new ChatReadEventVO(
                        ChatFanoutEvent.MESSAGE_READ,
                        event.conversationId(),
                        event.userId(),
                        event.lastReadMessageId(),
                        event.updateTime());
                messagingTemplate.convertAndSendToUser(
                        String.valueOf(event.userId()), "/queue/chat-read", readEvent);
            }
        } catch (Exception e) {
            log.error("聊天 fanout 事件处理失败", e);
        }
    }
}
