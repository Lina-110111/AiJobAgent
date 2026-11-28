package com.campus.jobagent.modules.auth.service;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.redis.service.RedisAtomicService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wf.captcha.SpecCaptcha;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 验证码服务：两种防机器人验证码，统一存入 Redis 并由 TTL 自动过期。
 *
 * <p>1. 图形数字验证码：easy-captcha 生成，答案写入 Redis，2 分钟过期。
 * <p>2. 顺序点选验证码：演示简化版，Redis 存正确点击下标序列；每次随机抽图并打乱，
 * 保证"换一批"能换出新的一组图片与点击顺序。
 * <p>两种验证码均为一次性消费：校验时取出即删除，防重放；
 * 未被消费的记录到期后由 Redis 按 TTL 自动清除。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CaptchaService {

    private static final Duration EXPIRE = Duration.ofMinutes(2);

    /** 点选验证码每批展示的图片数量 */
    private static final int CLICK_TILE_COUNT = 4;

    /** 动物图片池：文件名 -> 中文名，用于随机抽图与提示文案 */
    private static final Map<String, String> ANIMAL_POOL = new LinkedHashMap<>();

    static {
        ANIMAL_POOL.put("cat.jpg", "猫");
        ANIMAL_POOL.put("dog.jpg", "狗");
        ANIMAL_POOL.put("bird.jpg", "鸟");
        ANIMAL_POOL.put("fish.jpg", "鱼");
        ANIMAL_POOL.put("tiger.jpg", "虎");
        ANIMAL_POOL.put("rabbit.jpg", "兔");
        ANIMAL_POOL.put("panda.jpg", "熊猫");
        ANIMAL_POOL.put("monkey.jpg", "猴");
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;
    private final RedisAtomicService redisAtomicService;

    /**
     * 一次性取出并删除：交给 Lua 脚本在 Redis 内部原子完成（GET + DEL 一次执行）。
     * 取不到返回 null；取到后立即删除，避免验证码被并发请求重复使用。
     */
    private String takeOnce(String key) {
        return redisAtomicService.takeOnce(key);
    }

    /** 第一种：图形数字验证码。返回 captchaId + base64 图片。 */
    public Map<String, Object> image() {
        // 宽130、高48、6位字符
        SpecCaptcha captcha = new SpecCaptcha(130, 48, 6);
        String captchaId = UUID.randomUUID().toString();
        String code = captcha.text().toLowerCase();
        // 写 Redis，2 分钟后自动过期
        redisTemplate.opsForValue().set(RedisKeys.captchaImg(captchaId), code, EXPIRE);
        return Map.of(
                "captchaId", captchaId,
                "image", captcha.toBase64()
        );
    }

    /**
     * 第二种：顺序点选验证码。
     *
     * <p>从图片池随机抽 4 张并打乱展示顺序，再随机生成一组点击顺序，
     * 因此每次调用（前端"换一批"）都会得到不同的图片组合与不同的正确顺序。
     *
     * @return captchaId、images（展示顺序的文件名）、hint（正确点击顺序的中文名，供前端提示）
     */
    public Map<String, Object> click() {
        String captchaId = UUID.randomUUID().toString();

        // 1. 随机抽取图片并打乱展示顺序
        List<Map.Entry<String, String>> pool = new ArrayList<>(ANIMAL_POOL.entrySet());
        Collections.shuffle(pool, RANDOM);
        List<Map.Entry<String, String>> picked = new ArrayList<>(pool.subList(0, CLICK_TILE_COUNT));

        List<String> images = new ArrayList<>(CLICK_TILE_COUNT);
        for (Map.Entry<String, String> entry : picked) {
            images.add(entry.getKey());
        }

        // 2. 随机生成正确点击顺序：answer 中的元素是"第 N 次点击的图片下标"
        List<Integer> answer = new ArrayList<>(CLICK_TILE_COUNT);
        for (int i = 0; i < CLICK_TILE_COUNT; i++) {
            answer.add(i);
        }
        Collections.shuffle(answer, RANDOM);

        // 3. 按正确顺序生成提示文案（如 鸟 → 猫 → 鱼 → 狗）
        List<String> hint = new ArrayList<>(CLICK_TILE_COUNT);
        for (Integer index : answer) {
            hint.add(picked.get(index).getValue());
        }

        try {
            String json = objectMapper.writeValueAsString(answer);
            redisTemplate.opsForValue().set(RedisKeys.captchaClick(captchaId), json, EXPIRE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化点选验证码答案失败", e);
        }

        return Map.of(
                "captchaId", captchaId,
                "images", images,
                "hint", hint
        );
    }

    /** 校验图形验证码，一次性使用：取出即删除，失败或成功都不可复用。 */
    public boolean verifyImage(String captchaId, String inputCode) {
        if (captchaId == null || inputCode == null) {
            return false;
        }
        String saved = takeOnce(RedisKeys.captchaImg(captchaId));
        if (saved == null) {
            return false;
        }
        return saved.equalsIgnoreCase(inputCode.trim());
    }

    /** 校验顺序点选验证码，一次性使用：取出即删除。 */
    public boolean verifyClick(String captchaId, List<Integer> userClickOrder) {
        if (captchaId == null || userClickOrder == null) {
            return false;
        }
        String jsonAnswer = takeOnce(RedisKeys.captchaClick(captchaId));
        if (jsonAnswer == null) {
            return false;
        }
        List<Integer> correct;
        try {
            correct = objectMapper.readValue(jsonAnswer, new TypeReference<List<Integer>>() {
            });
        } catch (Exception e) {
            return false;
        }
        return correct.equals(userClickOrder);
    }

    /** 登录前强制校验两种验证码，任一失败抛业务异常。 */
    public void verifyBeforeLogin(String imageCaptchaId, String captchaCode,
                                  String clickCaptchaId, List<Integer> clickCaptcha) {
        if (!verifyImage(imageCaptchaId, captchaCode)) {
            throw BizException.of(ResultCode.CAPTCHA_ERROR, "图形验证码错误或已过期");
        }
        if (!verifyClick(clickCaptchaId, clickCaptcha)) {
            throw BizException.of(ResultCode.CAPTCHA_ERROR, "图片点选顺序错误");
        }
    }

    /** 演示用：只读导出 Redis 中尚未过期的验证码记录，不消费任何数据。 */
    public List<Map<String, Object>> snapshot() {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<String> keys = redisTemplate.keys(RedisKeys.PREFIX + "captcha:*");
        if (keys == null) {
            return list;
        }
        for (String key : keys) {
            String value = redisTemplate.opsForValue().get(key);
            if (value == null) {
                continue;
            }
            Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            long remaining = ttl == null ? 0 : Math.max(0L, ttl);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("kind", key.startsWith(RedisKeys.CAPTCHA_CLICK_PREFIX) ? "顺序点选验证码" : "图形验证码");
            item.put("valueMasked", maskValue(key, value));
            item.put("remainingSeconds", remaining);
            list.add(item);
        }
        list.sort((a, b) -> String.valueOf(a.get("key")).compareTo(String.valueOf(b.get("key"))));
        return list;
    }

    /** 演示用：当前验证码有效期（秒）。 */
    public long ttlSeconds() {
        return EXPIRE.toSeconds();
    }

    /** 值打码：图形验证码保留首尾各一位，点选序列把数字全部替换为星号。 */
    private String maskValue(String key, String raw) {
        if (raw == null || raw.isEmpty()) {
            return "***";
        }
        if (key.startsWith(RedisKeys.CAPTCHA_CLICK_PREFIX)) {
            return raw.replaceAll("\\d", "*");
        }
        if (raw.length() <= 2) {
            return "**";
        }
        return raw.charAt(0) + "**" + raw.charAt(raw.length() - 1);
    }
}
