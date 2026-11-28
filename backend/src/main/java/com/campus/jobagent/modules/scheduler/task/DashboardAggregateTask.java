package com.campus.jobagent.modules.scheduler.task;

import com.campus.jobagent.modules.dashboard.service.DashboardService;
import com.campus.jobagent.modules.scheduler.service.ScheduleLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 大屏预聚合定时任务：定时把看板数据算好写入 Redis，
 * 接口直接读缓存，避免每次请求都跑 6 条聚合 SQL。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DashboardAggregateTask {

    public static final String TASK_NAME = "dashboard-aggregate";

    private final DashboardService dashboardService;
    private final ScheduleLogService scheduleLogService;

    @Value("${app.scheduler.dashboard-cron:0 */5 * * * ?}")
    private String cronExpr;

    @Scheduled(cron = "${app.scheduler.dashboard-cron:0 */5 * * * ?}")
    public void aggregateDashboard() {
        LocalDateTime start = LocalDateTime.now();
        String status = "SUCCESS";
        String message = "ok";
        try {
            dashboardService.aggregateToCache();
            log.info("大屏预聚合完成");
        } catch (Exception e) {
            status = "FAILED";
            message = e.getMessage();
            log.error("大屏预聚合任务失败", e);
        } finally {
            scheduleLogService.record(TASK_NAME, cronExpr, start, LocalDateTime.now(), status, message);
        }
    }
}
