package com.campus.jobagent.modules.search.task;

import com.campus.jobagent.modules.scheduler.service.ScheduleLogService;
import com.campus.jobagent.modules.search.service.SearchSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 定时任务：MySQL → Elasticsearch 增量同步。
 *
 * <p>执行结果写入 sys_schedule_log，可在「日志中心 → 系统日志」看到 search-sync 任务记录。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SearchSyncTask {

    public static final String TASK_NAME = "search-sync";

    private final SearchSyncService searchSyncService;
    private final ScheduleLogService scheduleLogService;

    @Value("${app.search.sync-cron:0 */10 * * * ?}")
    private String cronExpr;

    @Scheduled(cron = "${app.search.sync-cron:0 */10 * * * ?}")
    public void syncToElasticsearch() {
        LocalDateTime start = LocalDateTime.now();
        String status = "SUCCESS";
        String message = "";
        try {
            message = searchSyncService.syncIncremental();
            log.info("全文索引增量同步完成：{}", message);
        } catch (Exception e) {
            status = "FAILED";
            message = e.getMessage();
            log.error("全文索引同步失败", e);
        } finally {
            scheduleLogService.record(TASK_NAME, cronExpr, start, LocalDateTime.now(), status, message);
        }
    }
}
