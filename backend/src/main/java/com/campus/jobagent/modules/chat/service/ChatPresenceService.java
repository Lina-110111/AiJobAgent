package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.common.constant.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * WebSocket 在线状态：Redis Hash 存储，key = job-agent:ws:online:<userId>，
 * field = STOMP sessionId，value = 最近心跳时间戳；整键 TTL 90 秒。
 *
 * <p>心跳保活：客户端每 20 秒发一次心跳，服务端刷新 field 与 TTL；
 * 客户端异常掉线没有心跳时，键会在 90 秒后自动过期，自然变为离线。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatPresenceService {

    /** 在线状态 TTL：大于 3 个心跳周期，容忍偶发丢包 */
    private static final Duration ONLINE_TTL = Duration.ofSeconds(90);

    private final StringRedisTemplate redisTemplate;

    /** 建立连接：记录 session。 */
    public void online(Long userId, String sessionId) {
        String key = RedisKeys.wsOnline(userId);
        redisTemplate.opsForHash().put(key, sessionId, String.valueOf(System.currentTimeMillis()));
        redisTemplate.expire(key, ONLINE_TTL);
    }

    /** 心跳：刷新 session 时间戳与整键 TTL。 */
    public void heartbeat(Long userId, String sessionId) {
        if (userId == null || sessionId == null) {
            return;
        }
        online(userId, sessionId);
    }

    /** 断开连接：移除该 session；该用户没有其他 session 时删除键。 */
    public void offline(Long userId, String sessionId) {
        String key = RedisKeys.wsOnline(userId);
        redisTemplate.opsForHash().delete(key, sessionId);
        Long size = redisTemplate.opsForHash().size(key);
        if (size == null || size == 0) {
            redisTemplate.delete(key);
        }
    }

    /** 是否在线（键未过期即存在）。 */
    public boolean isOnline(Long userId) {
        if (userId == null || userId <= 0) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(RedisKeys.wsOnline(userId)));
    }

    /** 当前在线用户 ID 列表（演示用，生产环境应改用 Redis Set 或独立在线表）。 */
    public List<Long> onlineUserIds() {
        List<Long> ids = new ArrayList<>();
        Set<String> keys = redisTemplate.keys(RedisKeys.WS_ONLINE_PREFIX + "*");
        if (keys == null) {
            return ids;
        }
        for (String key : keys) {
            try {
                ids.add(Long.valueOf(key.substring(RedisKeys.WS_ONLINE_PREFIX.length())));
            } catch (NumberFormatException ignored) {
                // 非用户键，忽略
            }
        }
        ids.sort(Long::compareTo);
        return ids;
    }

    public long onlineCount() {
        return onlineUserIds().size();
    }
}
