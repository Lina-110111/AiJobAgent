package com.campus.jobagent.modules.log.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.log.entity.SysLoginLog;
import com.campus.jobagent.modules.log.entity.SysOperationLog;
import com.campus.jobagent.modules.log.mapper.SysLoginLogMapper;
import com.campus.jobagent.modules.log.mapper.SysOperationLogMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 日志审计查询接口（系统操作日志 / 登录日志）。
 * 定时任务日志复用已有 {@code /api/scheduler/logs}。
 */
@Tag(name = "日志审计", description = "系统操作日志与登录日志查询")
@RestController
@RequestMapping("/api/logs")
@RequiredArgsConstructor
public class LogController {

    private final SysOperationLogMapper operationLogMapper;
    private final SysLoginLogMapper loginLogMapper;

    @Operation(summary = "分页查询系统操作日志")
    @GetMapping("/operations")
    public Result<Map<String, Object>> operations(
            @RequestParam(required = false) String module,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        long offset = (long) (safePage - 1) * safeSize;
        List<SysOperationLog> records = operationLogMapper.page(module, status, offset, safeSize);
        long total = operationLogMapper.count(module, status);
        return Result.ok(pageData(records, total, safePage, safeSize));
    }

    @Operation(summary = "分页查询登录日志")
    @GetMapping("/login")
    public Result<Map<String, Object>> login(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String loginType,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        long offset = (long) (safePage - 1) * safeSize;
        List<SysLoginLog> records = loginLogMapper.page(username, loginType, status, offset, safeSize);
        long total = loginLogMapper.count(username, loginType, status);
        return Result.ok(pageData(records, total, safePage, safeSize));
    }

    private Map<String, Object> pageData(List<?> records, long total, int page, int size) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", records);
        data.put("total", total);
        data.put("page", page);
        data.put("size", size);
        return data;
    }
}
