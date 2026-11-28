package com.campus.jobagent.modules.chat.mq;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.chat.dto.ChatDtos.MessageVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 把已提交到数据库的聊天事件广播给所有后端实例。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatFanoutPublisher {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public boolean publishMessage(MessageVO message, List<Long> recipientIds) {
        return publish(ChatFanoutEvent.message(recipientIds, message));
    }

    public boolean publishRead(Long conversationId, Long userId, Long lastReadMessageId) {
        return publish(ChatFanoutEvent.read(
                conversationId, userId, lastReadMessageId, LocalDateTime.now()));
    }

    private boolean publish(ChatFanoutEvent event) {
        try {
            redisTemplate.convertAndSend(
                    RedisKeys.CHAT_FANOUT_CHANNEL,
                    objectMapper.writeValueAsString(event));
            return true;
        } catch (Exception e) {
            log.error("聊天 fanout 发布失败，接收端可通过 afterId 补偿 eventType={}",
                    event.eventType(), e);
            return false;
        }
    }
}
