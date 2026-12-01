package com.campus.jobagent.modules.recommend.consumer;

import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import com.campus.jobagent.modules.recommend.service.FeatureService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * 用户行为 → 实时特征 消费者（实时推荐第 2 步入口）。
 *
 * <p>订阅 {@code user-behavior-topic}（埋点采集侧由 {@code UserBehaviorProducer} 生产），
 * 消费后调用 {@link FeatureService#aggregate(UserBehavior)} 写入 Redis 兴趣特征，
 * 业务处理成功后手动提交 offset（与现有消费者保持一致的 ack 模式）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BehaviorFeatureConsumer {

    private final ObjectMapper objectMapper;
    private final FeatureService featureService;

    @KafkaListener(
            topics = "${app.kafka.behavior-topic:user-behavior-topic}",
            groupId = "${app.recommend.feature-consumer-group:job-agent-recommend-feature}")
    public void onMessage(String payload, Acknowledgment ack) {
        UserBehavior behavior;
        try {
            behavior = objectMapper.readValue(payload, UserBehavior.class);
        } catch (Exception e) {
            // 坏消息重试无意义，记录后确认，避免阻塞分区
            log.error("特征消费：行为消息解析失败，跳过 payload={}", payload, e);
            ack.acknowledge();
            return;
        }
        try {
            featureService.aggregate(behavior);
            ack.acknowledge();
            log.info("实时特征更新完成 uid={} event={} category={}",
                    behavior.getUserId(), behavior.getEventType(), behavior.getCategory());
        } catch (Exception e) {
            // 处理失败不提交 offset，等待 Kafka 重投
            log.error("特征聚合失败，不提交 offset，等待重投 uid={}", behavior.getUserId(), e);
        }
    }
}
