package com.campus.jobagent.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 聊天消息持久化入口配置。
 */
@Slf4j
@Configuration
public class ChatKafkaConfig {

    @Bean
    public NewTopic chatMessageTopic(
            @Value("${app.kafka.chat-topic:chat-message-topic}") String topic,
            @Value("${app.kafka.chat-topic-partitions:3}") int partitions,
            @Value("${app.kafka.chat-topic-replicas:1}") short replicas) {
        return new NewTopic(topic, partitions, replicas);
    }

    @Bean
    public CommonErrorHandler chatKafkaErrorHandler() {
        // 数据库或 Redis fanout 暂时不可用时持续退避重试，不提交 offset。
        return new DefaultErrorHandler(
                (record, ex) -> log.error("聊天 Kafka 消息最终处理失败 offset={}, value={}",
                        record.offset(), record.value(), ex),
                new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
    }

    @Bean(name = "chatBatchKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<String, String> chatBatchKafkaListenerContainerFactory(
            KafkaProperties kafkaProperties,
            CommonErrorHandler chatKafkaErrorHandler,
            @Value("${app.kafka.chat-consumer-concurrency:1}") int concurrency) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(
                kafkaProperties.buildConsumerProperties()));
        factory.setBatchListener(true);
        factory.setConcurrency(concurrency);
        factory.setCommonErrorHandler(chatKafkaErrorHandler);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        return factory;
    }
}
