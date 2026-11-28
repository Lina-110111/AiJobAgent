package com.campus.jobagent.modules.job.event;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 投递事件：简历投递落库成功后，作为 Kafka 消息发送，消费者异步处理通知。
 */
public record JobApplyEvent(
        Long applicationId,
        Long jobId,
        String jobTitle,
        String companyName,
        Long studentId,
        String studentName,
        String status,
        LocalDateTime applyTime) implements Serializable {
}