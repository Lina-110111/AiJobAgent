package com.campus.jobagent.modules.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 在线注册表（Redis ZSET 实现，多实例共享）。
 *
 * <p>key = jobagent:chat:online，member = userId，score = 最后心跳毫秒。
 * 为什么不用 SET + key TTL：统计在线人数要扫全量，SET 做不到"过期自动剔除"，
 * 而 ZSET 一次 removeRangeByScore(0, now-TTL) 就把超时成员全清了。
 *
 * <p>为什么不用"Spring 会话事件"直接维护内存 Map：多实例部署时内存 Map 只看得见
 * 连在自己实例上的用户，/chat/stats 的在线数会永远偏小。ZSET 天然全实例共享。
 *
 * <p>TTL 60s：前端心跳 20s 一次（chat.ts startHeartbeat），留 3 次容错。
 */
@Component
@RequiredArgsConstructor
public class ChatOnlineRegistry {

    private static final String ONLINE_KEY = "jobagent:chat:online";
    private static final long TTL_MILLIS = 60_000L;

    private final StringRedisTemplate redis;

    /** 心跳/连接事件：续期 */
    public void beat(long userId) {
        redis.opsForZSet().add(ONLINE_KEY, String.valueOf(userId), System.currentTimeMillis());
    }

    /** 连接断开：立即摘除（不等 TTL，让"对方离线"尽快可见） */
    public void leave(long userId) {
        redis.opsForZSet().remove(ONLINE_KEY, String.valueOf(userId));
    }

    private void pruneExpired() {
        redis.opsForZSet().removeRangeByScore(ONLINE_KEY, 0, System.currentTimeMillis() - TTL_MILLIS);
    }

    public boolean isOnline(long userId) {
        Double score = redis.opsForZSet().score(ONLINE_KEY, String.valueOf(userId));
        return score != null && score > System.currentTimeMillis() - TTL_MILLIS;
    }

    /** 当前在线 userId 集合（stats 接口与 contacts 在线态填充用） */
    public Set<Long> onlineUserIds() {
        pruneExpired();
        Set<String> members = redis.opsForZSet().range(ONLINE_KEY, 0, -1);
        if (members == null) {
            return Set.of();
        }
        return members.stream().map(Long::valueOf).collect(Collectors.toSet());
    }

    public long onlineCount() {
        pruneExpired();
        Long size = redis.opsForZSet().zCard(ONLINE_KEY);
        return size == null ? 0 : size;
    }

    /** 目标列表里仍在线的子集：广播前过滤，离线用户不进广播目标 */
    public List<Long> filterOnline(List<Long> userIds) {
        pruneExpired();
        long deadline = System.currentTimeMillis() - TTL_MILLIS;
        return userIds.stream()
                .filter(id -> {
                    Double score = redis.opsForZSet().score(ONLINE_KEY, String.valueOf(id));
                    return score != null && score > deadline;
                })
                .toList();
    }
}
