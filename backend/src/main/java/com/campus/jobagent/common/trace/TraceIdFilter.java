package com.campus.jobagent.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 请求链路追踪过滤器：为每个请求生成 traceId，写入 MDC 并通过响应头返回。
 *
 * <p>日志 pattern 里用 {@code %X{traceId}} 输出，这样同一次请求打的日志可以按 traceId 串起来；
 * 前端/联调时响应头 {@code X-Trace-Id} 也能直接拿去和日志文件对照。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** MDC 键名 */
    public static final String MDC_KEY = "traceId";

    /** 响应头名 */
    public static final String HEADER_NAME = "X-Trace-Id";

    /** 只接受合法透传，防止日志注入 */
    private static final Pattern VALID_TRACE_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String incoming = request.getHeader(HEADER_NAME);
        String traceId = (incoming != null && VALID_TRACE_ID.matcher(incoming).matches())
                ? incoming
                : generateTraceId();

        MDC.put(MDC_KEY, traceId);
        // 响应提交前设置
        response.setHeader(HEADER_NAME, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static String generateTraceId() {
        return "tr" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
