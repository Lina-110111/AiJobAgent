package com.campus.jobagent.modules.behavior.producer;

import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * 用户行为埋点 Kafka 生产者。
 *
 * <p>落库成功后异步发送到 {@code user-behavior-topic}，供下游（实时推荐 / 行为分析）消费。
 * 采用 fire-and-forget + 回调日志：Kafka 不可用时不影响主链路落库，仅记录错误日志，
 * 符合课程项目“不过度设计”的要求（无需事务消息、死信队列等额外组件）。
 *
 * <p>topic 由公共层 {@code BehaviorKafkaConfig} 自动创建，分区数/副本数可在配置中调整。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserBehaviorProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    /** 埋点 topic，与 BehaviorKafkaConfig 中创建的 topic 保持一致 */
    @Value("${app.kafka.behavior-topic:user-behavior-topic}")
    private String topic;

    /**
     * 发送一条行为埋点消息。
     *
     * @param behavior 已落库的行为数据
     */
    public void send(UserBehavior behavior) {
        try {
            String payload = objectMapper.writeValueAsString(behavior);
            // key 取 userId：同一用户的行为固定进入同一分区，保证该用户行为的局部有序
            String key = behavior.getUserId() == null ? "anonymous" : String.valueOf(behavior.getUserId());
            kafkaTemplate.send(topic, key, payload)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("行为埋点发送失败 userId={} eventType={}",
                                    behavior.getUserId(), behavior.getEventType(), ex);
                        } else {
                            log.info("行为埋点已发送 userId={} eventType={} partition={} offset={}",
                                    behavior.getUserId(), behavior.getEventType(),
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            log.error("行为埋点序列化失败 userId={}", behavior.getUserId(), e);
        }
    }
}
