package com.campus.jobagent.modules.log.aspect;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.util.IpUtils;
import com.campus.jobagent.modules.auth.controller.EmailLoginController;
import com.campus.jobagent.modules.auth.controller.SmsLoginController;
import com.campus.jobagent.modules.auth.dto.AuthDtos;
import com.campus.jobagent.modules.log.service.LoginLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 登录日志切面：拦截三种登录方式（密码 / 短信 / 邮箱），记录登录审计日志。
 *
 * <p>不修改原有控制器代码，通过 AOP 无侵入采集。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class LoginLogAspect {

    private final LoginLogService loginLogService;

    @Around("execution(* com.campus.jobagent.modules.auth.controller.AuthController.login(..)) " +
            "|| execution(* com.campus.jobagent.modules.auth.controller.SmsLoginController.smsLogin(..)) " +
            "|| execution(* com.campus.jobagent.modules.auth.controller.EmailLoginController.emailLogin(..))")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        String methodName = pjp.getSignature().getName();
        String loginType = switch (methodName) {
            case "smsLogin" -> "SMS";
            case "emailLogin" -> "EMAIL";
            default -> "PASSWORD";
        };
        String identifier = extractIdentifier(pjp.getArgs());
        // 请求线程内解析 IP/UA，异步线程无法获取 RequestContext
        String clientIp = IpUtils.getClientIp();
        String userAgent = IpUtils.getUserAgent();

        boolean success = false;
        String failReason = null;
        Long userId = null;
        try {
            Object result = pjp.proceed();
            if (result instanceof Result<?> r) {
                success = r.isSuccess();
                if (!success) {
                    failReason = r.getMessage();
                } else {
                    userId = extractUserId(r.getData());
                }
            } else {
                success = true;
            }
            return result;
        } catch (Throwable t) {
            failReason = t.getMessage();
            throw t;
        } finally {
            loginLogService.recordAsync(identifier, userId, loginType, success, failReason,
                    clientIp, userAgent);
        }
    }

    private String extractIdentifier(Object[] args) {
        if (args == null || args.length == 0 || args[0] == null) {
            return null;
        }
        Object arg = args[0];
        if (arg instanceof AuthDtos.LoginRequest r) {
            return r.username();
        }
        if (arg instanceof SmsLoginController.SmsLoginRequest r) {
            return r.getPhone();
        }
        if (arg instanceof EmailLoginController.EmailLoginRequest r) {
            return r.getEmail();
        }
        return null;
    }

    private Long extractUserId(Object data) {
        if (data instanceof AuthDtos.LoginResponse r && r.user() != null) {
            return r.user().id();
        }
        if (data instanceof Map<?, ?> map) {
            Object uid = map.get("userId");
            if (uid instanceof Number n) {
                return n.longValue();
            }
        }
        return null;
    }
}
