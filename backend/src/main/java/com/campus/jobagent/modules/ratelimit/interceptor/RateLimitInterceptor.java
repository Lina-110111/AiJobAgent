package com.campus.jobagent.modules.ratelimit.interceptor;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.ratelimit.annotation.RateLimit;
import com.campus.jobagent.modules.ratelimit.service.RateLimitService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 限流拦截器：解析 Controller 方法上的 {@link RateLimit} 注解，命中则交给 Redis 计数服务判断。
 * 未标注注解的方法直接放行，不影响原有业务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;

    /** 限流总开关：false 时拦截器直接放行，便于紧急关闭。 */
    @Value("${app.rate-limit.enabled:true}")
    private boolean enabled;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!enabled || !(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RateLimit rateLimit = handlerMethod.getMethodAnnotation(RateLimit.class);
        if (rateLimit == null) {
            return true;
        }

        String key = buildKey(rateLimit, request, handlerMethod);
        boolean allowed = rateLimitService.tryAcquire(key, rateLimit.limit(), rateLimit.windowSeconds());
        if (allowed) {
            return true;
        }

        log.warn("接口被限流 key={} limit={} window={}s", key, rateLimit.limit(), rateLimit.windowSeconds());
        writeTooManyRequests(response);
        return false;
    }

    /** 组装限流键：维度 + 身份 + 方法 + 路径，保证不同接口、不同身份互不影响。 */
    private String buildKey(RateLimit rateLimit, HttpServletRequest request, HandlerMethod method) {
        String identity = switch (rateLimit.dimension()) {
            case USER -> currentUserIdOrIp(request);
            case IP -> "ip:" + request.getRemoteAddr();
        };
        return "ratelimit:" + rateLimit.dimension().name().toLowerCase() + ":" + identity
                + ":" + method.getMethod().getName() + ":" + request.getRequestURI();
    }

    /** 按用户限流时取不到登录态（未登录），回退到 IP，避免未登录请求无法限流。 */
    private String currentUserIdOrIp(HttpServletRequest request) {
        try {
            return "u:" + SecurityUtils.getUserId();
        } catch (Exception e) {
            return "ip:" + request.getRemoteAddr();
        }
    }

    private void writeTooManyRequests(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(ResultCode.TOO_MANY_REQUESTS)));
    }
}
