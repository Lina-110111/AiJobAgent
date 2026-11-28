package com.campus.jobagent.modules.ratelimit.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 限流计数服务：基于 Redis Lua 脚本做固定窗口计数。
 *
 * <p>为什么用 Lua：INCR 与 EXPIRE 必须一次原子完成，否则键若没设过期会被永久计数；
 * 脚本在 Redis 内执行期间不会插入其他命令，并发计数准确。
 *
 * <p>算法说明：固定窗口实现简单，临界窗口可能存在双倍突刺；生产高并发场景可替换为
 * 滑动窗口（ZSET 记录时间戳）或令牌桶（Lua 生成 / 消耗令牌），限流参数（阈值、窗口、维度）保持不变。
 */
@Service
public class RateLimitService {

    private static final DefaultRedisScript<Long> LIMIT_SCRIPT = new DefaultRedisScript<>();

    static {
        LIMIT_SCRIPT.setLocation(new ClassPathResource("lua/rate_limit.lua"));
        LIMIT_SCRIPT.setResultType(Long.class);
    }

    private final StringRedisTemplate redisTemplate;

    public RateLimitService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 尝试获取一次访问许可。
     *
     * @param key           限流键（维度 + 用户/IP + 方法 + 路径）
     * @param limit         窗口内最大次数
     * @param windowSeconds 窗口长度（秒）
     * @return true 放行；false 已超限
     */
    public boolean tryAcquire(String key, int limit, int windowSeconds) {
        Long allowed = redisTemplate.execute(LIMIT_SCRIPT, List.of(key),
                String.valueOf(limit), String.valueOf(windowSeconds));
        return allowed != null && allowed == 1L;
    }
}
