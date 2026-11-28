package com.campus.jobagent.security;

import com.campus.jobagent.common.constant.RedisKeys;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 登录会话服务：把登录成功后的会话信息写入 Redis。
 *
 * <p>JWT 本身是无状态令牌，这里在 Redis 额外保存一份服务端会话记录，
 * 用于：登录状态集中管理、登出时立即下线、答辩时直观展示"session 数据存放在 Redis"。
 * 会话键 {@code job-agent:session:<token>}，过期时间与 JWT 有效期保持一致，到期自动清除。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginSessionService {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 登录成功后写入会话。 */
    public void save(String token, LoginUser loginUser, long ttlMillis) {
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("userId", loginUser.getUserId());
        session.put("username", loginUser.getUsername());
        session.put("realName", loginUser.getRealName());
        session.put("roleCode", loginUser.getRoleCode());
        session.put("loginTime", Instant.now().getEpochSecond());
        try {
            String json = objectMapper.writeValueAsString(session);
            redisTemplate.opsForValue().set(RedisKeys.session(token), json, Duration.ofMillis(ttlMillis));
        } catch (Exception e) {
            // 会话写入失败不阻断登录流程，仅记录日志；令牌本身仍可按 JWT 校验
            log.warn("登录会话写入 Redis 失败: {}", e.getMessage());
        }
    }

    /** 登出：删除服务端会话，令牌立即下线。 */
    public void remove(String token) {
        if (token != null && !token.isBlank()) {
            redisTemplate.delete(RedisKeys.session(token));
        }
    }

    /** 会话是否仍在 Redis 中有效。 */
    public boolean exists(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        Boolean has = redisTemplate.hasKey(RedisKeys.session(token));
        return Boolean.TRUE.equals(has);
    }

    /** 演示用：列出当前 Redis 中的在线会话（不回显完整令牌）。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<String> keys = redisTemplate.keys(RedisKeys.SESSION_PREFIX + "*");
        if (keys == null) {
            return list;
        }
        for (String key : keys) {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null) {
                continue;
            }
            Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            Map<String, Object> item = new LinkedHashMap<>();
            try {
                Map<?, ?> session = objectMapper.readValue(json, Map.class);
                item.put("userId", session.get("userId"));
                item.put("username", session.get("username"));
                item.put("realName", session.get("realName"));
                item.put("roleCode", session.get("roleCode"));
                item.put("loginTime", session.get("loginTime"));
            } catch (Exception e) {
                item.put("raw", json);
            }
            item.put("remainingSeconds", ttl == null ? 0 : Math.max(0L, ttl));
            list.add(item);
        }
        list.sort((a, b) -> String.valueOf(a.get("username")).compareTo(String.valueOf(b.get("username"))));
        return list;
    }
}
