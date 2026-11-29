package com.campus.jobagent.modules.audit.aspect;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.util.IpUtils;
import com.campus.jobagent.modules.auth.dto.AuthDtos;
import com.campus.jobagent.modules.audit.entity.SysLoginLog;
import com.campus.jobagent.modules.audit.service.LoginLogService;
import com.campus.jobagent.modules.audit.support.LogMasker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 登录日志切面：覆盖密码、短信、邮箱三种登录方式，成功与失败都留痕。
 *
 * <p>失败原因来源有两类：业务异常（如密码错误、账号禁用）抛出的异常信息，
 * 以及接口直接返回 {@code Result.fail(...)}（如验证码错误、手机号未注册），两者都会采集。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class LoginLogAspect {

    private static final int REASON_MAX_LEN = 128;

    private final LoginLogService loginLogService;

    @Pointcut("execution(* com.campus.jobagent.modules.auth.controller.AuthController.login(..))")
    public void passwordLogin() {
    }

    @Pointcut("execution(* com.campus.jobagent.modules.auth.controller.SmsLoginController.smsLogin(..))")
    public void smsLogin() {
    }

    @Pointcut("execution(* com.campus.jobagent.modules.auth.controller.EmailLoginController.emailLogin(..))")
    public void emailLogin() {
    }

    @Around("passwordLogin() || smsLogin() || emailLogin()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        SysLoginLog entry = new SysLoginLog();
        entry.setTraceId(MDC.get("traceId"));
        entry.setLoginType(resolveLoginType(pjp));
        entry.setUsername(extractAccount(pjp.getArgs()));
        entry.setClientIp(IpUtils.getClientIp());
        entry.setUserAgent(IpUtils.getUserAgent());
        entry.setLoginTime(LocalDateTime.now());

        Throwable error = null;
        try {
            Object returnValue = pjp.proceed();
            applyResult(entry, returnValue);
            return returnValue;
        } catch (Throwable t) {
            error = t;
            entry.setStatus(0);
            entry.setFailReason(LogMasker.truncate(t.getMessage(), REASON_MAX_LEN));
            throw t;
        } finally {
            if (entry.getStatus() == null) {
                entry.setStatus(1);
            }
            if (error == null && entry.getStatus() == 0) {
                log.debug("登录失败已记录：username={}, type={}, reason={}",
                        entry.getUsername(), entry.getLoginType(), entry.getFailReason());
            }
            loginLogService.recordAsync(entry);
        }
    }

    /** 根据返回值判定成功/失败，并尽量取到 userId。 */
    private void applyResult(SysLoginLog entry, Object returnValue) {
        if (!(returnValue instanceof Result<?> result)) {
            entry.setStatus(1);
            return;
        }
        if (result.isSuccess()) {
            entry.setStatus(1);
            entry.setUserId(extractUserId(result.getData()));
            return;
        }
        entry.setStatus(0);
        entry.setFailReason(LogMasker.truncate(result.getMessage(), REASON_MAX_LEN));
    }

    private static Long extractUserId(Object data) {
        if (data instanceof AuthDtos.LoginResponse response) {
            return response.user() == null ? null : response.user().id();
        }
        if (data instanceof Map<?, ?> map) {
            Object value = map.get("userId");
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Long.parseLong(text);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 登录方式：按控制器类型区分。 */
    private static String resolveLoginType(ProceedingJoinPoint pjp) {
        String controller = pjp.getSignature().getDeclaringType().getSimpleName();
        return switch (controller) {
            case "SmsLoginController" -> "SMS";
            case "EmailLoginController" -> "EMAIL";
            default -> "PASSWORD";
        };
    }

    /**
     * 从登录请求参数里取账号：密码登录取 username，短信登录取 phone，邮箱登录取 email。
     */
    private static String extractAccount(Object[] args) {
        if (args == null) {
            return null;
        }
        for (String property : new String[]{"username", "phone", "email"}) {
            for (Object arg : args) {
                if (arg == null) {
                    continue;
                }
                Object value = readProperty(arg, property);
                if (value != null && !String.valueOf(value).isBlank()) {
                    return LogMasker.truncate(String.valueOf(value), 32);
                }
            }
        }
        return null;
    }

    /** 兼容 record 的 {@code username()} 与普通 POJO 的 {@code getUsername()}。 */
    private static Object readProperty(Object target, String property) {
        String capitalized = Character.toUpperCase(property.charAt(0)) + property.substring(1);
        for (String methodName : new String[]{property, "get" + capitalized}) {
            try {
                return target.getClass().getMethod(methodName).invoke(target);
            } catch (Exception ignored) {
                // 尝试下一个访问器
            }
        }
        return null;
    }
}
