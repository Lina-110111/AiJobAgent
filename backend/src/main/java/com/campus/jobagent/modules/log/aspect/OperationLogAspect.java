package com.campus.jobagent.modules.log.aspect;

import com.campus.jobagent.common.util.IpUtils;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.log.entity.SysOperationLog;
import com.campus.jobagent.modules.log.service.OperationLogService;
import com.campus.jobagent.security.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 操作日志切面：拦截所有 Controller 请求，采集接口审计日志（异步写库）。
 *
 * <p>采集字段：操作人、模块、操作描述、请求 URI/方法、参数（脱敏）、客户端 IP、
 * 成功/失败、异常信息、耗时。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLogAspect {

    /** 需要脱敏的参数键（不区分大小写） */
    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "\"(password|passwd|token|captcha|code|secret|authorization|clickcaptcha)\"\\s*:\\s*\"[^\"]*\"",
            Pattern.CASE_INSENSITIVE);

    private static final int PARAMS_MAX_LEN = 2000;

    private final OperationLogService operationLogService;
    private final ObjectMapper objectMapper;

    @Pointcut("execution(* com.campus.jobagent.modules..controller..*.*(..))")
    public void controllerPointcut() {
    }

    @Around("controllerPointcut()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.currentTimeMillis();
        SysOperationLog entry = new SysOperationLog();

        fillRequest(entry, pjp);
        fillCurrentUser(entry);

        Throwable error = null;
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            error = t;
            entry.setStatus(0);
            entry.setErrorMsg(truncate(t.getMessage(), 512));
            throw t;
        } finally {
            if (error == null) {
                entry.setStatus(1);
            }
            entry.setCostMs(System.currentTimeMillis() - start);
            if (entry.getCreateTime() == null) {
                entry.setCreateTime(LocalDateTime.now());
            }
            operationLogService.recordAsync(entry);
        }
    }

    private void fillRequest(SysOperationLog entry, ProceedingJoinPoint pjp) {
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        Method method = signature.getMethod();

        entry.setMethod(method.getDeclaringClass().getSimpleName() + "." + method.getName());

        // 模块名：优先取类上的 @Tag name，否则取包名倒数第二段
        Tag tag = method.getDeclaringClass().getAnnotation(Tag.class);
        entry.setModule(tag != null && tag.name() != null ? tag.name()
                : moduleFromPackage(method.getDeclaringClass().getPackageName()));

        // 操作描述：优先取方法上的 @Operation summary
        Operation op = method.getAnnotation(Operation.class);
        entry.setOperation(op != null && op.summary() != null && !op.summary().isBlank()
                ? op.summary() : method.getName());

        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest request = attrs.getRequest();
            entry.setRequestUri(request.getRequestURI());
            entry.setHttpMethod(request.getMethod());
            entry.setClientIp(IpUtils.getClientIp(request));
        }

        entry.setRequestParams(serializeArgs(pjp.getArgs(), signature.getParameterNames()));
    }

    /** 从 SecurityContext 读取当前用户（未登录则留空，不抛异常）。 */
    private void fillCurrentUser(SysOperationLog entry) {
        try {
            LoginUser user = SecurityUtils.getLoginUser();
            entry.setUserId(user.getUserId());
            entry.setUsername(user.getUsername());
            entry.setRoleCode(user.getRoleCode());
        } catch (Exception ignored) {
            // 未登录请求（如登录、注册、埋点上报）无操作人
        }
    }

    private String serializeArgs(Object[] args, String[] paramNames) {
        if (args == null || args.length == 0) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg instanceof HttpServletRequest || arg instanceof HttpServletResponse
                    || arg instanceof MultipartFile || arg == null) {
                continue;
            }
            String name = (paramNames != null && i < paramNames.length) ? paramNames[i] : "arg" + i;
            map.put(name, arg);
        }
        if (map.isEmpty()) {
            return null;
        }
        try {
            String json = objectMapper.writeValueAsString(map);
            json = SENSITIVE_KEY.matcher(json).replaceAll("\"$1\":\"***\"");
            return truncate(json, PARAMS_MAX_LEN);
        } catch (Exception e) {
            return "[参数序列化失败]";
        }
    }

    private static String moduleFromPackage(String packageName) {
        if (packageName == null) {
            return "";
        }
        String[] parts = packageName.split("\\.");
        // com.campus.jobagent.modules.job.controller -> job
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!"controller".equals(parts[i]) && !"modules".equals(parts[i])) {
                return parts[i];
            }
        }
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
