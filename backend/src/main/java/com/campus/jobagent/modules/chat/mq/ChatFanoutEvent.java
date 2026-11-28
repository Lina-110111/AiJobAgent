package com.campus.jobagent.modules.chat.mq;

import com.campus.jobagent.modules.chat.dto.ChatDtos.MessageVO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Redis Pub/Sub 跨实例 fanout 事件。
 */
public record ChatFanoutEvent(
        String eventType,
        List<Long> recipientIds,
        MessageVO message,
        Long conversationId,
        Long userId,
        Long lastReadMessageId,
        LocalDateTime updateTime
) {

    public static final String MESSAGE_CREATED = "MESSAGE_CREATED";
    public static final String MESSAGE_READ = "MESSAGE_READ";

    public static ChatFanoutEvent message(List<Long> recipientIds, MessageVO message) {
        return new ChatFanoutEvent(
                MESSAGE_CREATED, recipientIds, message, null, null, null, null);
    }

    public static ChatFanoutEvent read(Long conversationId, Long userId,
                                       Long lastReadMessageId, LocalDateTime updateTime) {
        return new ChatFanoutEvent(
                MESSAGE_READ, null, null, conversationId, userId, lastReadMessageId, updateTime);
    }
}
