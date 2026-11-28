package com.campus.jobagent.modules.scheduler.service;

import com.campus.jobagent.modules.scheduler.entity.SysScheduleLog;
import com.campus.jobagent.modules.scheduler.mapper.SysScheduleLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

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
}
