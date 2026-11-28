package com.campus.jobagent.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 用户行为埋点 Kafka 配置（公共层，由组长统一维护）。
 */
@Configuration
public class BehaviorKafkaConfig {

    @Bean
    public NewTopic userBehaviorTopic(
            @Value("${app.kafka.behavior-topic:user-behavior-topic}") String topic,
            @Value("${app.kafka.behavior-topic-partitions:3}") int partitions,
            @Value("${app.kafka.behavior-topic-replicas:1}") short replicas) {
        return new NewTopic(topic, partitions, replicas);
    }
}