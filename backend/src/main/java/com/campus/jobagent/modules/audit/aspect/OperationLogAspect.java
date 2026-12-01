package com.campus.jobagent.modules.audit.aspect;

import com.campus.jobagent.common.util.IpUtils;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.audit.entity.SysOperationLog;
import com.campus.jobagent.modules.audit.service.OperationLogService;
import com.campus.jobagent.modules.audit.support.LogMasker;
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
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 操作日志切面：拦截所有业务 Controller，采集接口审计日志（异步写库 + 写审计文件）。
 *
 * <p>采集字段：操作人/角色、模块、操作描述、请求 URI/方法、参数（脱敏）、客户端 IP、
 * 成功/失败、异常信息、耗时、traceId。
 *
 * <p>排除日志查询接口自身，避免“查日志”这个动作反复写日志造成噪声。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLogAspect {

    private static final int PARAMS_MAX_LEN = 2000;
    private static final int ERROR_MAX_LEN = 512;

    private final OperationLogService operationLogService;
    private final ObjectMapper objectMapper;

    @Pointcut("execution(* com.campus.jobagent.modules..controller..*.*(..)) "
            + "&& !within(com.campus.jobagent.modules.audit.controller.LogController) "
            + "&& !within(com.campus.jobagent.modules.behavior.controller.UserBehaviorController) "
            + "&& !within(com.campus.jobagent.modules.search.controller.SearchController)")
    public void controllerPointcut() {
    }

    @Around("controllerPointcut()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.currentTimeMillis();
        SysOperationLog entry = new SysOperationLog();

        // 请求线程内取：MDC、SecurityContext、RequestContext 在异步线程会丢失
        entry.setTraceId(MDC.get("traceId"));
        fillRequest(entry, pjp);
        fillCurrentUser(entry);

        Throwable error = null;
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            error = t;
            entry.setStatus(0);
            entry.setErrorMsg(LogMasker.truncate(t.getMessage(), ERROR_MAX_LEN));
            throw t;
        } finally {
            if (error == null) {
                entry.setStatus(1);
            }
            entry.setCostMs(System.currentTimeMillis() - start);
            entry.setCreateTime(LocalDateTime.now());
            entry.setRequestParams(serializeArgs(pjp.getArgs(), pjp));
            operationLogService.recordAsync(entry);
        }
    }

    /** 请求信息：模块、操作描述、方法名、URI、HTTP 方法、IP。 */
    private void fillRequest(SysOperationLog entry, ProceedingJoinPoint pjp) {
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        Method method = signature.getMethod();

        entry.setMethod(method.getDeclaringClass().getSimpleName() + "." + method.getName());

        // 模块名：优先取类上的 @Tag name，否则取包名里的业务段
        Tag tag = method.getDeclaringClass().getAnnotation(Tag.class);
        entry.setModule(tag != null && tag.name() != null && !tag.name().isBlank()
                ? tag.name() : moduleFromPackage(method.getDeclaringClass().getPackageName()));

        // 操作描述：优先取方法上的 @Operation summary
        Operation operation = method.getAnnotation(Operation.class);
        entry.setOperation(operation != null && operation.summary() != null && !operation.summary().isBlank()
                ? operation.summary() : method.getName());

        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletRequest request = attrs.getRequest();
            entry.setRequestUri(request.getRequestURI());
            entry.setHttpMethod(request.getMethod());
            entry.setClientIp(IpUtils.getClientIp(request));
        }
    }

    /** 当前登录用户（未登录接口留空，不抛异常）。 */
    private void fillCurrentUser(SysOperationLog entry) {
        try {
            LoginUser user = SecurityUtils.getLoginUser();
            entry.setUserId(user.getUserId());
            entry.setUsername(user.getUsername());
            entry.setRoleCode(user.getRoleCode());
        } catch (Exception ignored) {
            // 登录、注册、埋点上报等匿名接口无操作人
        }
    }

    /** 参数摘要：跳过 Servlet/文件对象，序列化后脱敏、截断。 */
    private String serializeArgs(Object[] args, ProceedingJoinPoint pjp) {
        if (args == null || args.length == 0) {
            return null;
        }
        MethodSignature signature = (MethodSignature) pjp.getSignature();
        String[] paramNames = signature.getParameterNames();

        Map<String, Object> argMap = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            if (arg == null || arg instanceof HttpServletRequest || arg instanceof HttpServletResponse
                    || arg instanceof MultipartFile) {
                continue;
            }
            String name = (paramNames != null && i < paramNames.length) ? paramNames[i] : "arg" + i;
            argMap.put(name, arg);
        }
        if (argMap.isEmpty()) {
            return null;
        }
        try {
            String json = objectMapper.writeValueAsString(argMap);
            return LogMasker.truncate(LogMasker.mask(json), PARAMS_MAX_LEN);
        } catch (Exception e) {
            return "[参数序列化失败]";
        }
    }

    private static String moduleFromPackage(String packageName) {
        if (packageName == null) {
            return "";
        }
        String[] parts = packageName.split("\\.");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!"controller".equals(parts[i]) && !"modules".equals(parts[i])) {
                return parts[i];
            }
        }
        return "";
    }
}
