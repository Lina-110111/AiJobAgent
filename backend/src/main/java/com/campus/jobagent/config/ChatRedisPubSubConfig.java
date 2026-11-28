package com.campus.jobagent.config;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.chat.mq.ChatFanoutListener;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 聊天跨实例广播：每个后端实例都订阅同一个 Redis channel。
 */
@Configuration
@RequiredArgsConstructor
public class ChatRedisPubSubConfig {

    private final ChatFanoutListener chatFanoutListener;

    @Bean
    public RedisMessageListenerContainer chatFanoutListenerContainer(
            RedisConnectionFactory connectionFactory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                chatFanoutListener, new ChannelTopic(RedisKeys.CHAT_FANOUT_CHANNEL));
        return container;
    }
}
