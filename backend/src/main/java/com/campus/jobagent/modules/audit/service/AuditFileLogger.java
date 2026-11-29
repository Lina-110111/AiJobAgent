package com.campus.jobagent.modules.audit.service;

import com.campus.jobagent.modules.audit.entity.SysLoginLog;
import com.campus.jobagent.modules.audit.entity.SysOperationLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计文件输出：把操作日志/登录日志同时写一份 JSON 行到独立审计文件（logger 名 {@code AUDIT}）。
 *
 * <p>落库是为了页面查询，落文件是为了“即使数据库挂了也有原始凭证”，
 * 并且日志文件可以被 Filebeat/Logstash 等采集，符合日志采集 + 审计的要求。
 *
 * <p>审计文件由 {@code logback-spring.xml} 中的 AUDIT_FILE appender 单独输出，
 * 不与应用日志混在一起。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditFileLogger {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final ObjectMapper objectMapper;

    /** 操作日志落文件。 */
    public void writeOperation(SysOperationLog entry) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("logType", "OPERATION");
        line.put("traceId", entry.getTraceId());
        line.put("time", format(entry.getCreateTime()));
        line.put("userId", entry.getUserId());
        line.put("username", entry.getUsername());
        line.put("roleCode", entry.getRoleCode());
        line.put("module", entry.getModule());
        line.put("operation", entry.getOperation());
        line.put("method", entry.getMethod());
        line.put("requestUri", entry.getRequestUri());
        line.put("httpMethod", entry.getHttpMethod());
        line.put("clientIp", entry.getClientIp());
        line.put("params", entry.getRequestParams());
        line.put("status", entry.getStatus());
        line.put("errorMsg", entry.getErrorMsg());
        line.put("costMs", entry.getCostMs());
        write(line);
    }

    /** 登录日志落文件。 */
    public void writeLogin(SysLoginLog entry) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("logType", "LOGIN");
        line.put("traceId", entry.getTraceId());
        line.put("time", format(entry.getLoginTime()));
        line.put("userId", entry.getUserId());
        line.put("username", entry.getUsername());
        line.put("loginType", entry.getLoginType());
        line.put("clientIp", entry.getClientIp());
        line.put("userAgent", entry.getUserAgent());
        line.put("status", entry.getStatus());
        line.put("failReason", entry.getFailReason());
        write(line);
    }

    private void write(Map<String, Object> line) {
        try {
            AUDIT.info(objectMapper.writeValueAsString(line));
        } catch (Exception e) {
            log.debug("审计日志序列化失败：{}", e.getMessage());
        }
    }

    private static String format(LocalDateTime time) {
        return (time == null ? LocalDateTime.now() : time).format(TIME);
    }
}
