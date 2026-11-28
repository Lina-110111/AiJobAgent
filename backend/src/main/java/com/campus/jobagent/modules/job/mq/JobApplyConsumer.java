package com.campus.jobagent.modules.job.mq;

import com.campus.jobagent.modules.job.event.JobApplyEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 投递事件消费者：
 * 1) 模拟发送短信/邮件（耗时 2 秒）；
 * 2) 通过 WebSocket 推送给前端监控大屏；
 * 3) 业务处理成功后手动提交 offset。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobApplyConsumer {

    private final ObjectMapper objectMapper;
    private final SimpMessagingTemplate messagingTemplate;

    @KafkaListener(
            topics = "${app.kafka.topic:job-apply-topic}",
            groupId = "${KAFKA_CONSUMER_GROUP:job-agent-job-apply}")
    public void onMessage(String payload, Acknowledgment ack) {
        JobApplyEvent event;
        try {
            event = objectMapper.readValue(payload, JobApplyEvent.class);
        } catch (Exception e) {
            // 坏消息重试也没用，记录后确认，避免阻塞整个分区
            log.error("投递事件解析失败，跳过该消息 payload={}", payload, e);
            ack.acknowledge();
            return;
        }

        try {
            // 模拟耗时操作：发短信 / 发邮件
            Thread.sleep(2000);

            log.info("【Kafka 消费】{} 投递了 {}-{}（applicationId={}），通知已发送",
                    event.studentName(), event.companyName(), event.jobTitle(), event.applicationId());

            Map<String, Object> push = new LinkedHashMap<>();
            push.put("applicationId", event.applicationId());
            push.put("studentName", event.studentName());
            push.put("jobTitle", event.jobTitle());
            push.put("companyName", event.companyName());
            push.put("status", event.status());
            push.put("applyTime", event.applyTime());
            messagingTemplate.convertAndSend("/topic/job-apply", push);

            // 业务成功后才提交 offset：中途失败不 ack，Kafka 会重新投递
            ack.acknowledge();
            log.info("offset 已手动提交 applicationId={}", event.applicationId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("投递通知被中断，不提交 offset applicationId={}", event.applicationId());
        } catch (Exception e) {
            log.error("投递通知处理失败，不提交 offset，等待重投 applicationId={}", event.applicationId(), e);
        }
    }
}