package com.campus.jobagent.modules.recommend.dto;

import lombok.Data;

import java.util.List;

/**
 * 用户兴趣特征画像（实时推荐第 2 步：实时特征查询结果）。
 *
 * <p>数据来源：Kafka 消费行为埋点 → Redis 聚合，见 {@code FeatureService}。
 */
@Data
public class FeatureProfileVO {

    private Long userId;

    /** 长期兴趣：类别 topN（ZSet 累计加权分） */
    private List<FeatureItem> topCategories;

    /** 长期兴趣：关键词 topN（ZSet 累计加权分） */
    private List<FeatureItem> topKeywords;

    /** 滑动窗口内（最近 windowHours）的类别 topN */
    private List<FeatureItem> recentTopCategories;

    /** 滑动窗口时长（小时） */
    private long windowHours;

    @Data
    public static class FeatureItem {
        private String name;
        private double score;

        public FeatureItem(String name, double score) {
            this.name = name;
            this.score = score;
        }
    }
}
