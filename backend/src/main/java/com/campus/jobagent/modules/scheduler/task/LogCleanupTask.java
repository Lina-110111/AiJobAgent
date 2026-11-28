package com.campus.jobagent.modules.scheduler.task;

import com.campus.jobagent.modules.log.mapper.SysLoginLogMapper;
import com.campus.jobagent.modules.log.mapper.SysOperationLogMapper;
import com.campus.jobagent.modules.scheduler.service.ScheduleLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 日志清理定时任务：定期删除超过保留天数的操作日志 / 登录日志，防止日志表无限膨胀。
 *
 * <p>复用项目定时器框架（{@code @EnableScheduling} + {@link ScheduleLogService} 执行记录），
 * 对应“定时器”任务：数据大屏之外的另一个定时任务实例。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogCleanupTask {

    public static final String TASK_NAME = "log-cleanup";

    private final SysOperationLogMapper operationLogMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final ScheduleLogService scheduleLogService;

    @Value("${app.scheduler.log-cleanup-cron:0 0 3 * * ?}")
    private String cronExpr;

    @Value("${app.scheduler.log-retention-days:30}")
    private int retentionDays;

    @Scheduled(cron = "${app.scheduler.log-cleanup-cron:0 0 3 * * ?}")
    public void cleanup() {
        LocalDateTime start = LocalDateTime.now();
        String status = "SUCCESS";
        String message = null;
        try {
            LocalDateTime before = LocalDateTime.now().minusDays(retentionDays);
            int opCount = operationLogMapper.deleteBefore(before);
            int loginCount = loginLogMapper.deleteBefore(before);
            message = String.format("清理完成：操作日志 %d 条，登录日志 %d 条（保留 %d 天）",
                    opCount, loginCount, retentionDays);
            log.info(message);
        } catch (Exception e) {
            status = "FAILED";
            message = e.getMessage();
            log.error("日志清理任务失败", e);
        } finally {
            scheduleLogService.record(TASK_NAME, cronExpr, start, LocalDateTime.now(), status, message);
        }
    }
}
