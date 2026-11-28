package com.campus.jobagent.modules.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.constant.RoleCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.auth.dto.AuthDtos.LoginRequest;
import com.campus.jobagent.modules.auth.dto.AuthDtos.LoginResponse;
import com.campus.jobagent.modules.auth.dto.AuthDtos.MeResponse;
import com.campus.jobagent.modules.auth.dto.AuthDtos.RegisterRequest;
import com.campus.jobagent.modules.user.dto.UserVO;
import com.campus.jobagent.modules.user.entity.SysUser;
import com.campus.jobagent.modules.user.mapper.SysPermissionMapper;
import com.campus.jobagent.modules.user.mapper.SysUserMapper;
import com.campus.jobagent.security.JwtTokenProvider;
import com.campus.jobagent.security.LoginUser;
import com.campus.jobagent.security.LoginSessionService;
import com.campus.jobagent.security.LoginUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 认证服务：注册、登录、当前用户。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final LoginUserService loginUserService;
    private final LoginSessionService loginSessionService;
    private final CaptchaService captchaService;

    /** 注册：账号唯一性校验 + 密码加密存储。 */
    @Transactional(rollbackFor = Exception.class)
    public UserVO register(RegisterRequest request) {
        Long count = sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.username()));
        if (count != null && count > 0) {
            throw BizException.of(ResultCode.USERNAME_EXISTS);
        }
        if (!RoleCode.isValid(request.roleCode())) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色编码不合法");
        }
        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setRealName(request.realName());
        user.setRoleCode(request.roleCode());
        user.setPhone(request.phone());
        user.setEmail(request.email());
        user.setStatus(1);
        user.setDeleted(0);
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());
        sysUserMapper.insert(user);
        log.info("新用户注册成功：username={}, role={}", user.getUsername(), user.getRoleCode());
        return UserVO.from(user);
    }

    /** 登录：校验账号密码并签发 JWT。 */
    public LoginResponse login(LoginRequest request) {
        // 阶段4：登录前强制校验两种验证码，失败抛出业务异常，不进入登录逻辑
        captchaService.verifyBeforeLogin(
                request.imageCaptchaId(), request.captchaCode(),
                request.clickCaptchaId(), request.clickCaptcha());

        SysUser user = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.username())
                .last("limit 1"));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw BizException.of(ResultCode.PASSWORD_ERROR);
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw BizException.of(ResultCode.USER_DISABLED);
        }
        LoginUser loginUser = loginUserService.toLoginUser(user);
        String token = jwtTokenProvider.generateToken(loginUser);
        // 登录成功：会话信息写入 Redis，登出时可按令牌下线
        loginSessionService.save(token, loginUser, jwtTokenProvider.getExpireMillis());
        return new LoginResponse(token, jwtTokenProvider.getExpireMillis(), UserVO.from(user));
    }

    /** 查询当前登录用户。 */
    public UserVO currentUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw BizException.of(ResultCode.USER_NOT_FOUND);
        }
        return UserVO.from(user);
    }

    /**
     * 查询当前登录用户，并附带该用户从 RBAC 表里查出来的细粒度权限码。
     *
     * <p>前端据此做按钮级显隐（hasPerm），后端 {@code @PreAuthorize} 做最终拦截，
     * 两边用的是同一份权限数据。
     */
    public MeResponse currentUserWithPermissions(Long userId) {
        UserVO vo = currentUser(userId);
        List<String> permissions = sysPermissionMapper.findPermCodesByUserId(userId);
        return new MeResponse(vo, permissions == null ? List.of() : permissions);
    }

    /** 生成登录令牌（短信登录等场景复用）。 */
    public Map<String, Object> generateTokenForUser(SysUser user) {
        LoginUser loginUser = loginUserService.toLoginUser(user);
        String token = jwtTokenProvider.generateToken(loginUser);
        // 短信/邮箱登录同样把会话写入 Redis
        loginSessionService.save(token, loginUser, jwtTokenProvider.getExpireMillis());
        return Map.of(
                "token", token,
                "userId", user.getId(),
                "username", user.getUsername(),
                "realName", user.getRealName() != null ? user.getRealName() : "",
                "role", user.getRoleCode()
        );
    }
}
