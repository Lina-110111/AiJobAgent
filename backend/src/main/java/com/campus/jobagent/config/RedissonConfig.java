package com.campus.jobagent.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 配置：提供分布式锁客户端。
 *
 * <p>连接信息直接复用 {@code spring.data.redis.*}，不额外增加配置项；
 * 只引入 redisson 核心包（不引 starter），避免与 Spring Data Redis 的版本绑定。
 */
@Configuration
public class RedissonConfig {

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(RedisProperties properties) {
        Config config = new Config();
        String password = properties.getPassword();
        SingleServerConfig server = config.useSingleServer()
                .setAddress("redis://" + properties.getHost() + ":" + properties.getPort())
                .setPassword(password == null || password.isBlank() ? null : password)
                .setDatabase(properties.getDatabase());
        if (properties.getTimeout() != null) {
            server.setTimeout((int) properties.getTimeout().toMillis());
        }
        return Redisson.create(config);
    }
}
