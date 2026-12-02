package com.campus.jobagent.modules.behavior.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.behavior.dto.BehaviorReportRequest;
import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import com.campus.jobagent.modules.behavior.service.UserBehaviorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户行为埋点接口。
 *
 * <p>采集链路：前端 POST 埋点数据 → {@link #report} → Service 校验 → 落库 MySQL + 发送 Kafka。
 *
 * <p>上报接口 {@code /api/behaviors/report} 已加入安全白名单（见 SecurityConstants）：
 * 未登录的游客行为也允许上报，此时 userId 取请求体传入值；已登录则以后端登录态为准。
 * 查询接口 {@code /api/behaviors/my} 需登录。
 */
@Tag(name = "用户行为埋点", description = "行为数据上报、查询")
@RestController
@RequestMapping("/api/behaviors")
@RequiredArgsConstructor
public class UserBehaviorController {

    private final UserBehaviorService behaviorService;

    @Operation(summary = "上报一条用户行为（采集入口）")
    @PostMapping("/report")
    public Result<UserBehavior> report(@Valid @RequestBody BehaviorReportRequest req,
                                       HttpServletRequest request) {
        String clientIp = resolveClientIp(request);
        return Result.ok("行为已上报", behaviorService.report(req, clientIp));
    }

    @Operation(summary = "分页查询当前用户的行为记录（验证落库用）")
    @GetMapping("/my")
    public Result<Page<UserBehavior>> myBehaviors(@RequestParam(defaultValue = "1") long pageNum,
                                                  @RequestParam(defaultValue = "10") long pageSize) {
        return Result.ok(behaviorService.pageMyBehaviors(pageNum, pageSize));
    }

    /**
     * 解析客户端真实 IP，兼容 Nginx 等反向代理场景。
     */
    private String resolveClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (isBlankOrUnknown(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (isBlankOrUnknown(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多级代理时 X-Forwarded-For 为逗号分隔，取第一个即为真实客户端 IP
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }

    private boolean isBlankOrUnknown(String ip) {
        return ip == null || ip.isBlank() || "unknown".equalsIgnoreCase(ip);
    }
}
