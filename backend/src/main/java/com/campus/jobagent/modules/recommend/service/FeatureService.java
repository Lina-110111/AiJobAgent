package com.campus.jobagent.modules.recommend.service;

import com.campus.jobagent.common.constant.RedisKeys;
import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import com.campus.jobagent.modules.recommend.dto.FeatureProfileVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户兴趣特征服务（实时推荐第 2 步：实时特征）。
 *
 * <p>链路：Kafka 消费 {@code user-behavior-topic} → {@link #aggregate(UserBehavior)} 写入 Redis →
 * {@link #getProfile(Long, int)} 提供特征查询接口。
 *
 * <p>Redis 设计（键见 {@link RedisKeys}）：
 * <ul>
 *   <li>{@code feature:user:category:<userId>}：ZSet，member=类别，score=累计加权分（长期兴趣）。</li>
 *   <li>{@code feature:user:keyword:<userId>}：ZSet，member=关键词，score=累计加权分（长期兴趣）。</li>
 *   <li>{@code feature:user:window:<userId>}：ZSet，member=事件摘要 JSON，score=事件时间戳(秒)，
 *       消费时裁剪窗口外旧数据，用于滑动窗口内的实时聚合。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FeatureService {

    /** 长期兴趣键保留 30 天，到期自动清除冷用户 */
    private static final Duration FEATURE_TTL = Duration.ofDays(30);

    /** 滑动窗口键保留 7 天 */
    private static final Duration WINDOW_TTL = Duration.ofDays(7);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    /** 滑动窗口时长（小时），默认 168（7 天） */
    @Value("${app.recommend.window-hours:168}")
    private int windowHours;

    /** 默认返回 topN */
    @Value("${app.recommend.top-n:10}")
    private int defaultTopN;

    /**
     * 行为权重：投递 > 点击 > 搜索 > 浏览 > 停留。
     * 停留行为额外按停留时长加权（每 30 秒 +1）。
     */
    private double weightOf(String eventType, Integer staySeconds) {
        if (eventType == null) {
            return 1;
        }
        return switch (eventType) {
            case "APPLY" -> 5;
            case "CLICK" -> 3;
            case "SEARCH" -> 2;
            case "VIEW" -> 1;
            case "STAY" -> 1 + (staySeconds == null ? 0 : staySeconds / 30.0);
            default -> 1;
        };
    }

    /**
     * 聚合一条用户行为：写入长期兴趣 ZSet + 滑动窗口 ZSet。
     * 由 Kafka 消费者调用，Redis 异常不抛出（避免阻塞消费 offset 提交）。
     */
    public void aggregate(UserBehavior behavior) {
        if (behavior == null || behavior.getUserId() == null) {
            return;
        }
        Long uid = behavior.getUserId();
        double weight = weightOf(behavior.getEventType(), behavior.getStaySeconds());

        // 1) 类别兴趣（长期累计）
        if (behavior.getCategory() != null && !behavior.getCategory().isBlank()) {
            String category = behavior.getCategory().trim();
            redis.opsForZSet().incrementScore(RedisKeys.featureUserCategory(uid), category, weight);
            redis.expire(RedisKeys.featureUserCategory(uid), FEATURE_TTL);
        }

        // 2) 关键词兴趣（长期累计，主要来自 SEARCH）
        if (behavior.getKeywords() != null && !behavior.getKeywords().isBlank()) {
            for (String keyword : splitKeywords(behavior.getKeywords())) {
                redis.opsForZSet().incrementScore(RedisKeys.featureUserKeyword(uid), keyword, weight);
            }
            redis.expire(RedisKeys.featureUserKeyword(uid), FEATURE_TTL);
        }

        // 3) 滑动窗口原始事件：score=事件时间戳(秒)，并裁剪窗口外数据
        try {
            long epochSec = toEpochSeconds(behavior.getEventTime());
            String member = objectMapper.writeValueAsString(Map.of(
                    "id", behavior.getId() == null ? "" : String.valueOf(behavior.getId()),
                    "type", behavior.getEventType() == null ? "" : behavior.getEventType(),
                    "category", behavior.getCategory() == null ? "" : behavior.getCategory(),
                    "keywords", behavior.getKeywords() == null ? "" : behavior.getKeywords()
            ));
            String windowKey = RedisKeys.featureUserWindow(uid);
            redis.opsForZSet().add(windowKey, member, epochSec);
            long cutoff = Instant.now().minus(Duration.ofHours(windowHours)).getEpochSecond();
            redis.opsForZSet().removeRangeByScore(windowKey, 0, cutoff);
            redis.expire(windowKey, WINDOW_TTL);
        } catch (Exception e) {
            log.warn("写入行为滑动窗口失败 uid={}", uid, e);
        }
    }

    /** 查询当前用户的完整特征画像。 */
    public FeatureProfileVO getProfile(Long userId) {
        return getProfile(userId, defaultTopN);
    }

    /** 查询指定用户的特征画像（topN 可配）。 */
    public FeatureProfileVO getProfile(Long userId, int topN) {
        int n = Math.max(1, Math.min(topN, 100));
        FeatureProfileVO vo = new FeatureProfileVO();
        vo.setUserId(userId);
        vo.setTopCategories(topFromZSet(RedisKeys.featureUserCategory(userId), n));
        vo.setTopKeywords(topFromZSet(RedisKeys.featureUserKeyword(userId), n));
        vo.setRecentTopCategories(recentTopCategories(userId, windowHours, n));
        vo.setWindowHours(windowHours);
        return vo;
    }

    /** 读取 ZSet 的 topN（倒序，带分数）。 */
    private List<FeatureProfileVO.FeatureItem> topFromZSet(String key, int topN) {
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redis.opsForZSet().reverseRangeWithScores(key, 0, topN - 1);
        List<FeatureProfileVO.FeatureItem> list = new ArrayList<>();
        if (tuples == null) {
            return list;
        }
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() != null) {
                double score = tuple.getScore() == null ? 0 : tuple.getScore();
                list.add(new FeatureProfileVO.FeatureItem(tuple.getValue(), score));
            }
        }
        return list;
    }

    /**
     * 滑动窗口内的类别 topN：取最近 windowHours 的事件，在内存中聚合计数。
     * 这一步体现“滑动窗口”语义：只统计窗口期内的行为。
     */
    public List<FeatureProfileVO.FeatureItem> recentTopCategories(Long userId, int hours, int topN) {
        String key = RedisKeys.featureUserWindow(userId);
        long now = Instant.now().getEpochSecond();
        long min = now - Duration.ofHours(hours).getSeconds();
        Set<String> members = redis.opsForZSet().rangeByScore(key, min, now);
        Map<String, Double> counter = new LinkedHashMap<>();
        if (members != null) {
            for (String member : members) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = objectMapper.readValue(member, Map.class);
                    Object category = map.get("category");
                    if (category != null && !category.toString().isBlank()) {
                        counter.merge(category.toString().trim(), 1.0, Double::sum);
                    }
                } catch (Exception ignored) {
                    // 单条坏数据不影响整体聚合
                }
            }
        }
        return counter.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(topN)
                .map(e -> new FeatureProfileVO.FeatureItem(e.getKey(), e.getValue()))
                .toList();
    }

    private List<String> splitKeywords(String keywords) {
        List<String> list = new ArrayList<>();
        for (String s : keywords.split("[,，\\s]+")) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private long toEpochSeconds(LocalDateTime time) {
        if (time == null) {
            return Instant.now().getEpochSecond();
        }
        return time.atZone(ZoneId.systemDefault()).toEpochSecond();
    }
}
