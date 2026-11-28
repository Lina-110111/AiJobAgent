package com.campus.jobagent.modules.job.dto;

import java.util.List;
import java.util.Map;

/**
 * HR 投递大屏统计数据，字段与前端 HrScreenStats 一一对应。
 */
public record HrScreenStatsVO(
        long jobCount,
        long applicationCount,
        long pendingCount,
        long interviewingCount,
        long offerCount,
        List<Map<String, Object>> statusDistribution,
        List<Map<String, Object>> jobRanking,
        List<Map<String, Object>> trend,
        List<LatestApplyVO> latest
) {
}
