package com.campus.jobagent.modules.auth.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.constant.SecurityConstants;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.auth.dto.AuthDtos.LoginRequest;
import com.campus.jobagent.modules.auth.dto.AuthDtos.LoginResponse;
import com.campus.jobagent.modules.auth.dto.AuthDtos.MeResponse;
import com.campus.jobagent.modules.auth.dto.AuthDtos.RegisterRequest;
import com.campus.jobagent.modules.auth.service.AuthService;
import com.campus.jobagent.modules.user.dto.UserVO;
import com.campus.jobagent.security.LoginSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 认证接口：注册、登录、当前用户。
 */
@Tag(name = "认证", description = "注册 / 登录 / 当前用户")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final LoginSessionService loginSessionService;

    @Operation(summary = "用户注册")
    @PostMapping("/register")
    public Result<UserVO> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok("注册成功", authService.register(request));
    }

    @Operation(summary = "用户登录")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok("登录成功", authService.login(request));
    }

    @Operation(summary = "获取当前登录用户（含权限码）")
    @GetMapping("/me")
    public Result<MeResponse> me() {
        return Result.ok(authService.currentUserWithPermissions(SecurityUtils.getUserId()));
    }

    @Operation(summary = "退出登录：删除 Redis 中的服务端会话")
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        String token = resolveToken(request);
        loginSessionService.remove(token);
        return Result.ok("已退出登录", null);
    }

    @Operation(summary = "演示查看：当前 Redis 中的在线会话")
    @GetMapping("/sessions")
    public Result<Map<String, Object>> sessions() {
        List<Map<String, Object>> sessions = loginSessionService.list();
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("storeType", "Redis（job-agent:session:*）");
        data.put("total", sessions.size());
        data.put("sessions", sessions);
        return Result.ok(data);
    }

    /** 从请求头解析 Bearer 令牌。 */
    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(SecurityConstants.AUTH_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(SecurityConstants.TOKEN_PREFIX)) {
            return header.substring(SecurityConstants.TOKEN_PREFIX.length()).trim();
        }
        return null;
    }
}
