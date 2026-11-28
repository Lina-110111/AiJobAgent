package com.campus.jobagent.modules.log.service;

import com.campus.jobagent.modules.log.entity.SysLoginLog;
import com.campus.jobagent.modules.log.mapper.SysLoginLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 登录日志服务：异步写库，避免拖慢登录接口。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginLogService {

    private final SysLoginLogMapper loginLogMapper;

    @Async("logTaskExecutor")
    public void recordAsync(String username, Long userId, String loginType,
                            boolean success, String failReason,
                            String clientIp, String userAgent) {
        try {
            SysLoginLog entry = new SysLoginLog();
            entry.setUsername(truncate(username, 32));
            entry.setUserId(userId);
            entry.setLoginType(loginType);
            entry.setStatus(success ? 1 : 0);
            entry.setFailReason(truncate(failReason, 255));
            entry.setClientIp(clientIp);
            entry.setUserAgent(userAgent);
            entry.setLoginTime(LocalDateTime.now());
            loginLogMapper.insert(entry);
        } catch (Exception e) {
            log.error("写入登录日志失败 username={}", username, e);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
