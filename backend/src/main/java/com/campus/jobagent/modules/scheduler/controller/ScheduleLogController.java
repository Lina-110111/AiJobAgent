package com.campus.jobagent.modules.scheduler.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.scheduler.entity.SysScheduleLog;
import com.campus.jobagent.modules.scheduler.mapper.SysScheduleLogMapper;
import com.campus.jobagent.modules.scheduler.task.DashboardAggregateTask;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 定时任务管理（执行记录查询 + 手动触发，供演示和日志页面使用）。
 */
@Tag(name = "定时任务", description = "执行记录查询与手动触发")
@RestController
@RequestMapping("/api/scheduler")
@RequiredArgsConstructor
public class ScheduleLogController {

    private final SysScheduleLogMapper mapper;
    private final DashboardAggregateTask dashboardAggregateTask;

    @Operation(summary = "定时任务执行记录（分页）")
    @GetMapping("/logs")
    public Result<Map<String, Object>> logs(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<SysScheduleLog> records = mapper.page((safePage - 1) * safeSize, safeSize);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", records);
        data.put("total", mapper.countAll());
        data.put("page", safePage);
        data.put("size", safeSize);
        return Result.ok(data);
    }

    @Operation(summary = "手动触发大屏预聚合（演示用）")
    @PostMapping("/dashboard/run")
    public Result<Void> runDashboard() {
        dashboardAggregateTask.aggregateDashboard();
        return Result.ok();
    }
}