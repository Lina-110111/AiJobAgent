package com.campus.jobagent.modules.audit.service;

import com.campus.jobagent.modules.audit.entity.SysOperationLog;
import com.campus.jobagent.modules.audit.mapper.SysOperationLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作日志服务：异步写库 + 写审计文件，以及分页查询与统计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OperationLogService {

    private final SysOperationLogMapper operationLogMapper;
    private final AuditFileLogger auditFileLogger;

    /**
     * 异步记录一条操作日志。
     *
     * <p>由切面在请求线程采集完毕后调用；写库失败只告警，不影响业务。
     */
    @Async("logTaskExecutor")
    public void recordAsync(SysOperationLog entry) {
        if (entry == null) {
            return;
        }
        try {
            operationLogMapper.insert(entry);
        } catch (Exception e) {
            log.warn("操作日志入库失败：module={}, uri={}, reason={}",
                    entry.getModule(), entry.getRequestUri(), e.getMessage());
        }
        try {
            auditFileLogger.writeOperation(entry);
        } catch (Exception e) {
            log.warn("操作日志写文件失败：{}", e.getMessage());
        }
    }

    /**
     * 分页查询操作日志。
     */
    public Map<String, Object> page(String module, Integer status, String username,
                                    LocalDateTime begin, LocalDateTime end, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        long offset = (long) (safePage - 1) * safeSize;

        List<SysOperationLog> records = operationLogMapper.page(
                trimToNull(module), status, trimToNull(username), begin, end, offset, safeSize);
        long total = operationLogMapper.count(trimToNull(module), status, trimToNull(username), begin, end);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", records);
        data.put("total", total);
        data.put("page", safePage);
        data.put("size", safeSize);
        return data;
    }

    /**
     * 统计最近 N 天的操作总量、失败数、平均耗时。
     */
    public Map<String, Object> stats(int days) {
        int safeDays = Math.min(Math.max(days, 1), 90);
        LocalDateTime begin = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();
        LocalDateTime end = LocalDate.now().plusDays(1).atStartOfDay();

        Map<String, Object> row = operationLogMapper.stats(begin, end);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("days", safeDays);
        data.put("total", toLong(row == null ? null : row.get("total")));
        data.put("fail", toLong(row == null ? null : row.get("fail")));
        data.put("avgCostMs", toLong(row == null ? null : row.get("avg_cost_ms")));
        return data;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return new BigDecimal(String.valueOf(value)).longValue();
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
