package com.campus.jobagent.modules.audit.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.audit.service.LoginLogService;
import com.campus.jobagent.modules.audit.service.OperationLogService;
import com.campus.jobagent.modules.scheduler.service.ScheduleLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 日志中心查询接口：系统操作日志、登录日志的分页查询与统计概览。
 *
 * <p>对应前端“日志中心”三个 Tab（系统日志 / 操作日志 / 登录日志），
 * 分页结构统一为 {@code {records, total, page, size}}，前端直接复用现有表格组件。
 */
@Tag(name = "日志中心", description = "系统操作日志与登录日志查询")
@RestController
@RequestMapping("/api/logs")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class LogController {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final OperationLogService operationLogService;
    private final LoginLogService loginLogService;
    private final ScheduleLogService scheduleLogService;

    @Operation(summary = "分页查询操作日志")
    @GetMapping("/operations")
    public Result<Map<String, Object>> operations(
            @RequestParam(required = false) String module,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String begin,
            @RequestParam(required = false) String end,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.ok(operationLogService.page(module, status, username,
                parseTime(begin, false), parseTime(end, true), page, size));
    }

    @Operation(summary = "分页查询登录日志")
    @GetMapping("/login")
    public Result<Map<String, Object>> login(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String loginType,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String begin,
            @RequestParam(required = false) String end,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.ok(loginLogService.page(username, loginType, status,
                parseTime(begin, false), parseTime(end, true), page, size));
    }

    @Operation(summary = "日志统计概览（最近 N 天）")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary(@RequestParam(defaultValue = "7") int days) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("operations", operationLogService.stats(days));
        data.put("login", loginLogService.stats(days));
        data.put("schedule", scheduleLogService.stats(days));
        return Result.ok(data);
    }

    /**
     * 宽松解析时间：支持 {@code yyyy-MM-dd}、{@code yyyy-MM-dd HH:mm:ss}、ISO 格式。
     * 纯日期作为 end 时取次日 00:00（右开区间，含当天）。
     */
    private static LocalDateTime parseTime(String value, boolean endOfDay) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            if (text.length() == 10) {
                LocalDate date = LocalDate.parse(text);
                return endOfDay ? date.plusDays(1).atStartOfDay() : date.atStartOfDay();
            }
            if (text.contains("T")) {
                LocalDateTime dateTime = LocalDateTime.parse(text);
                return endOfDay ? dateTime.plusNanos(1) : dateTime;
            }
            LocalDateTime dateTime = LocalDateTime.parse(text, DATE_TIME);
            return endOfDay ? dateTime.plusNanos(1) : dateTime;
        } catch (DateTimeParseException e) {
            // 参数不合法按未传处理，避免一个筛选条件让整个查询失败
            return null;
        }
    }
}
