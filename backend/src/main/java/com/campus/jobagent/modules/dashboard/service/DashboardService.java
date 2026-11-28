package com.campus.jobagent.modules.dashboard.service;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.dashboard.dto.DashboardVO;
import com.campus.jobagent.modules.dashboard.mapper.DashboardMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 就业数据看板服务。
 *
 * <p>读路径：优先读 Redis 预聚合缓存；未命中则实时计算并回填。
 * 写路径：由 {@code DashboardAggregateTask} 定时调用 {@link #aggregateToCache()} 刷新缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private final DashboardMapper dashboardMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 看板总览：缓存优先，未命中实时计算并回填。 */
    public DashboardVO overview() {
        try {
            String cached = redisTemplate.opsForValue().get(RedisKeys.DASHBOARD_OVERVIEW_CACHE);
            if (cached != null) {
                return objectMapper.readValue(cached, DashboardVO.class);
            }
        } catch (Exception e) {
            log.warn("读取大屏缓存失败，回退实时统计：{}", e.getMessage());
        }
        DashboardVO vo = computeNow();
        saveCache(vo);
        return vo;
    }

    /** 实时计算看板数据（原逻辑保持不变）。 */
    public DashboardVO computeNow() {
        Map<String, Object> counts = dashboardMapper.employmentCount();
        long total = toLong(counts == null ? null : counts.get("total"));
        long passed = toLong(counts == null ? null : counts.get("passed"));
        double rate = total == 0 ? 0D : Math.round(passed * 1000.0 / total) / 10.0;

        List<Map<String, Object>> industry = dashboardMapper.industryDistribution();
        List<Map<String, Object>> salary = dashboardMapper.salaryAnalysis();
        List<Map<String, Object>> trend = dashboardMapper.applicationTrend();
        List<Map<String, Object>> status = dashboardMapper.applicationStatusDistribution();
        Map<String, Object> statistics = dashboardMapper.platformStatistics();
        return new DashboardVO(rate, industry, salary, trend, status, statistics);
    }

    /** 定时任务入口：计算并写入缓存。 */
    public void aggregateToCache() {
        saveCache(computeNow());
    }

    private void saveCache(DashboardVO vo) {
        try {
            redisTemplate.opsForValue().set(
                    RedisKeys.DASHBOARD_OVERVIEW_CACHE,
                    objectMapper.writeValueAsString(vo),
                    CACHE_TTL);
        } catch (Exception e) {
            log.warn("写入大屏缓存失败：{}", e.getMessage());
        }
    }

    private long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}