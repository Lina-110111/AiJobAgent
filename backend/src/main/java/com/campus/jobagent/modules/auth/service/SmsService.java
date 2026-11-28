package com.campus.jobagent.modules.auth.service;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.redis.service.RedisAtomicService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Random;

/**
 * 短信验证码服务：验证码存入 Redis，5 分钟自动过期，一次性消费。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SmsService {

    /** 短信验证码有效期 5 分钟 */
    private static final Duration CODE_EXPIRE = Duration.ofMinutes(5);

    private final StringRedisTemplate redisTemplate;
    private final RedisAtomicService redisAtomicService;

    /**
     * 发送短信验证码（先 Mock，验证码直接打日志里）
     */
    public void sendSmsCode(String phone) {
        // 生成6位随机数字验证码
        String code = String.format("%06d", new Random().nextInt(1000000));

        // 存到 Redis，5 分钟后自动过期
        redisTemplate.opsForValue().set(RedisKeys.smsCode(phone), code, CODE_EXPIRE);

        // Mock：验证码直接打印到后端日志里
        log.info("========== 短信验证码发送成功 ==========");
        log.info("手机号: {}", phone);
        log.info("验证码: {}", code);
        log.info("有效期: 5分钟");
        log.info("======================================");
    }

    /**
     * 校验验证码：取出即删除，防止重复使用；不存在或已过期返回 false。
     */
    public boolean validateCode(String phone, String code) {
        // 取出即删除由 Lua 脚本原子完成，避免并发请求重复使用同一个验证码
        String saved = redisAtomicService.takeOnce(RedisKeys.smsCode(phone));
        if (saved == null) {
            log.warn("验证码已过期或未发送: {}", phone);
            return false;
        }
        boolean valid = saved.equals(code);
        if (!valid) {
            log.warn("短信验证码错误: {}", phone);
        }
        return valid;
    }
}
