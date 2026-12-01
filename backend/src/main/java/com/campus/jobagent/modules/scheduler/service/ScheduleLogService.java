package com.campus.jobagent.modules.scheduler.service;

import com.campus.jobagent.modules.scheduler.entity.SysScheduleLog;
import com.campus.jobagent.modules.scheduler.mapper.SysScheduleLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 定时任务执行记录写入。
 */
@Service
@RequiredArgsConstructor
public class ScheduleLogService {

    private final SysScheduleLogMapper mapper;

    public void record(String taskName, String cronExpr, LocalDateTime startTime,
                       LocalDateTime endTime, String status, String message) {
        SysScheduleLog log = new SysScheduleLog();
        log.setTaskName(taskName);
        log.setCronExpr(cronExpr);
        log.setStartTime(startTime);
        log.setEndTime(endTime);
        log.setCostMs(Duration.between(startTime, endTime).toMillis());
        log.setStatus(status);
        log.setMessage(message != null && message.length() > 500 ? message.substring(0, 500) : message);
        log.setCreateTime(LocalDateTime.now());
        mapper.insert(log);
    }

    /**
     * 统计最近 N 天的任务执行次数与失败次数（供日志中心顶部概览使用）。
     */
    public Map<String, Object> stats(int days) {
        int safeDays = Math.min(Math.max(days, 1), 90);
        LocalDateTime begin = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();
        LocalDateTime end = LocalDate.now().plusDays(1).atStartOfDay();
        Map<String, Object> row = mapper.stats(begin, end);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("days", safeDays);
        data.put("total", row == null ? 0L : toLong(row.get("total")));
        data.put("fail", row == null ? 0L : toLong(row.get("fail")));
        return data;
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
