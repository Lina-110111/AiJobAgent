package com.campus.jobagent.modules.auth.service;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.redis.service.RedisAtomicService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Random;

/**
 * 邮箱验证码服务：验证码存入 Redis，5 分钟自动过期，一次性消费。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    /** 邮箱验证码有效期 5 分钟 */
    private static final Duration EXPIRE = Duration.ofMinutes(5);

    private final JavaMailSender mailSender;
    private final StringRedisTemplate redisTemplate;
    private final RedisAtomicService redisAtomicService;

    /**
     * 发送邮箱验证码
     */
    public void sendEmailCode(String email) {
        // 生成6位随机验证码
        String code = String.format("%06d", new Random().nextInt(1000000));

        // 存到 Redis，5 分钟后自动过期
        redisTemplate.opsForValue().set(RedisKeys.emailCode(email), code, EXPIRE);

        // 发邮件
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom("1183385627@qq.com"); // 你的QQ邮箱
        message.setTo(email);
        message.setSubject("AiStudentJobAgent 验证码");
        message.setText("您的验证码是：" + code + "，5分钟内有效。");

        mailSender.send(message);
        log.info("邮箱验证码已发送至: {}", email);
    }

    /**
     * 校验验证码：取出即删除，防止重复使用；不存在或已过期返回 false。
     */
    public boolean validateCode(String email, String code) {
        // 取出即删除由 Lua 脚本原子完成，避免并发请求重复使用同一个验证码
        String saved = redisAtomicService.takeOnce(RedisKeys.emailCode(email));
        if (saved == null) {
            return false;
        }
        return saved.equals(code);
    }
}
