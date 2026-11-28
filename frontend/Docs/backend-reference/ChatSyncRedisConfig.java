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
 * 关键点（合入时别漏）：
 * 1. setTopic 必须在 afterPropertiesSet 之前设好，或改用 addMessageListener 动态注册；
 *    这里用构造期注册，实例启动即订阅，不依赖第一个消息到达才建订阅。
 * 2. 每个实例都要有自己的容器实例（本地 bean），订阅的是同一个 channel 名 —— 这就是 fanout。
 * 3. 订阅回调运行在 Redis 监听线程上，不要在里面做 DB 查询；只做"查本机会话表 + 直投"。
 *    本实现里 hasLocalSession 只读内存注册表，符合该约束。
 *
 * 【未在本机编译验证】本机无后端源码，按 Spring Data Redis 3.x API 编写；
 * 若工程用的是 spring-boot-starter-data-redis 2.x，API 名称一致，无需改动。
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
        // 广播只是加速器，允许在 Redis 抖动时短暂失败，不要让容器反复重启拖垮应用启动
        container.setRecoveryInterval(5000L);
        return container;
    }
}
