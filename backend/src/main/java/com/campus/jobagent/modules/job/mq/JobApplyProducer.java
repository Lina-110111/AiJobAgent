package com.campus.jobagent.modules.job.mq;

import com.campus.jobagent.modules.job.event.JobApplyEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * 投递事件生产者：投递接口保存数据库成功后，把事件异步发送到 Kafka。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobApplyProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topic:job-apply-topic}")
    private String topic;

    public void send(JobApplyEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            // key 用 applicationId：同一投递事件固定进同一分区，保证局部有序
            kafkaTemplate.send(topic, String.valueOf(event.applicationId()), payload)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("投递事件发送失败 applicationId={}", event.applicationId(), ex);
                        } else {
                            log.info("投递事件已发送 applicationId={} partition={} offset={}",
                                    event.applicationId(),
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            log.error("投递事件序列化失败 applicationId={}", event.applicationId(), e);
        }
    }
}