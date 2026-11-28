package com.campus.jobagent.config;

import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 聊天跨实例广播的 Redis 监听容器。
 *
 * <p>要点：
 * 1. 每个实例都各有一个容器 bean，订阅同一频道 —— 这就是 fanout；
 * 2. 回调运行在 Redis 监听线程上，只做"查内存注册表 + 直投"，不做 DB 查询；
 * 3. 广播只是加速器：Redis 抖动时允许订阅短暂中断（5s 自动恢复），
 *    期间漏掉的事件由客户端游标补拉兜底，不能让应用启动失败。
 */
@Configuration
public class ChatSyncRedisConfig {

    @Bean
    public RedisMessageListenerContainer chatSyncListenerContainer(
            RedisConnectionFactory connectionFactory,
            ChatBroadcast.Subscriber chatBroadcastSubscriber) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(chatBroadcastSubscriber, new ChannelTopic(ChatBroadcast.CHANNEL));
        container.setRecoveryInterval(5000L);
        return container;
    }
}
