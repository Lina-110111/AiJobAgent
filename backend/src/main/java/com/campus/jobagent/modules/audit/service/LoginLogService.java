package com.campus.jobagent.modules.audit.service;

import com.campus.jobagent.modules.audit.entity.SysLoginLog;
import com.campus.jobagent.modules.audit.mapper.SysLoginLogMapper;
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
 * 登录日志服务：异步写库 + 写审计文件，以及分页查询与统计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginLogService {

    private final SysLoginLogMapper loginLogMapper;
    private final AuditFileLogger auditFileLogger;

    /**
     * 异步记录一条登录日志（成功与失败都记）。
     */
    @Async("logTaskExecutor")
    public void recordAsync(SysLoginLog entry) {
        if (entry == null) {
            return;
        }
        try {
            loginLogMapper.insert(entry);
        } catch (Exception e) {
            log.warn("登录日志入库失败：username={}, reason={}", entry.getUsername(), e.getMessage());
        }
        try {
            auditFileLogger.writeLogin(entry);
        } catch (Exception e) {
            log.warn("登录日志写文件失败：{}", e.getMessage());
        }
    }

    /**
     * 分页查询登录日志。
     */
    public Map<String, Object> page(String username, String loginType, Integer status,
                                    LocalDateTime begin, LocalDateTime end, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        long offset = (long) (safePage - 1) * safeSize;

        List<SysLoginLog> records = loginLogMapper.page(
                trimToNull(username), trimToNull(loginType), status, begin, end, offset, safeSize);
        long total = loginLogMapper.count(trimToNull(username), trimToNull(loginType), status, begin, end);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", records);
        data.put("total", total);
        data.put("page", safePage);
        data.put("size", safeSize);
        return data;
    }

    /**
     * 统计最近 N 天的登录次数、失败次数、去重登录用户数。
     */
    public Map<String, Object> stats(int days) {
        int safeDays = Math.min(Math.max(days, 1), 90);
        LocalDateTime begin = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();
        LocalDateTime end = LocalDate.now().plusDays(1).atStartOfDay();

        Map<String, Object> row = loginLogMapper.stats(begin, end);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("days", safeDays);
        data.put("total", toLong(row == null ? null : row.get("total")));
        data.put("fail", toLong(row == null ? null : row.get("fail")));
        data.put("successUsers", toLong(row == null ? null : row.get("success_users")));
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
