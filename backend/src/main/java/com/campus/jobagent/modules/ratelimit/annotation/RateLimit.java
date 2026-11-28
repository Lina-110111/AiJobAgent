package com.campus.jobagent.modules.ratelimit.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口限流注解：标注在 Controller 方法上，由限流拦截器解析。
 *
 * <p>对应网关层限流的核心参数：阈值 {@link #limit()}、时间窗口 {@link #windowSeconds()}、
 * 限流维度 {@link #dimension()}。本工程为单体 Spring Boot，没有独立网关模块，
 * 限流在应用内以「拦截器 + Redis 计数」实现，参数思想与网关限流（令牌桶 / 漏桶 / 固定窗口）一一对应。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {

    /** 窗口内允许访问的最大次数（限流阈值，等价网关配置中的 QPS / 次数上限）。 */
    int limit() default 10;

    /** 限流统计窗口长度，单位秒（等价网关配置中的时间窗口）。 */
    int windowSeconds() default 1;

    /** 限流维度：按登录用户，或按来源 IP。 */
    Dimension dimension() default Dimension.USER;

    enum Dimension {
        /** 按登录用户 ID 限流；未登录时自动回退到来源 IP。 */
        USER,
        /** 按来源 IP 限流。 */
        IP
    }
}
