package com.campus.jobagent.modules.job.dto;

/**
 * HR 投递大屏中的最新投递记录。
 */
public record LatestApplyVO(
        Long applicationId,
        Long jobId,
        String studentName,
        String jobTitle,
        String companyName,
        String status,
        String applyTime
) {
}
