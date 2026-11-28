package com.campus.jobagent.common.constant;

/**
 * Redis 键规则统一管理。
 *
 * <p>所有键带 {@code job-agent:} 前缀，便于在 Redis 中按前缀扫描、统计与演示查看。
 * 各类键的过期时间由对应业务服务通过 TTL 写入，到期后 Redis 自动清除。
 */
public final class RedisKeys {

    /** 全局键前缀 */
    public static final String PREFIX = "job-agent:";

    /** 图形数字验证码：job-agent:captcha:img:<captchaId> */
    public static final String CAPTCHA_IMG_PREFIX = PREFIX + "captcha:img:";

    /** 顺序点选验证码：job-agent:captcha:click:<captchaId> */
    public static final String CAPTCHA_CLICK_PREFIX = PREFIX + "captcha:click:";

    /** 短信验证码：job-agent:sms:code:<手机号> */
    public static final String SMS_CODE_PREFIX = PREFIX + "sms:code:";

    /** 邮箱验证码：job-agent:email:code:<邮箱> */
    public static final String EMAIL_CODE_PREFIX = PREFIX + "email:code:";

    /** 登录会话：job-agent:session:<token> */
    public static final String SESSION_PREFIX = PREFIX + "session:";

    /** 岗位列表缓存：job-agent:cache:job:list:<分页与筛选参数> */
    public static final String JOB_LIST_CACHE_PREFIX = PREFIX + "cache:job:list:";

    /** WebSocket 在线状态：job-agent:ws:online:<userId>（Hash：sessionId -> 最近心跳时间，带 TTL） */
    public static final String WS_ONLINE_PREFIX = PREFIX + "ws:online:";

    /** 聊天跨实例 fanout 频道 */
    public static final String CHAT_FANOUT_CHANNEL = PREFIX + "chat:fanout";

    /** 大屏预聚合缓存：job-agent:cache:dashboard:overview */
    public static final String DASHBOARD_OVERVIEW_CACHE = PREFIX + "cache:dashboard:overview";

    /** 用户兴趣特征（ZSet）：job-agent:feature:user:category:<userId> */
    public static final String FEATURE_USER_CATEGORY_PREFIX = PREFIX + "feature:user:category:";

    /** 用户兴趣特征（ZSet）：job-agent:feature:user:keyword:<userId> */
    public static final String FEATURE_USER_KEYWORD_PREFIX = PREFIX + "feature:user:keyword:";

    /** 用户近期行为滑动窗口（ZSet）：job-agent:feature:user:window:<userId>，score=事件时间戳(秒)，member=事件摘要JSON */
    public static final String FEATURE_USER_WINDOW_PREFIX = PREFIX + "feature:user:window:";

    private RedisKeys() {
    }

    public static String wsOnline(Long userId) {
        return WS_ONLINE_PREFIX + userId;
    }

    public static String captchaImg(String captchaId) {
        return CAPTCHA_IMG_PREFIX + captchaId;
    }

    public static String captchaClick(String captchaId) {
        return CAPTCHA_CLICK_PREFIX + captchaId;
    }

    public static String smsCode(String phone) {
        return SMS_CODE_PREFIX + phone;
    }

    public static String emailCode(String email) {
        return EMAIL_CODE_PREFIX + email;
    }

    public static String session(String token) {
        return SESSION_PREFIX + token;
    }

    public static String featureUserCategory(Long userId) {
        return FEATURE_USER_CATEGORY_PREFIX + userId;
    }

    public static String featureUserKeyword(Long userId) {
        return FEATURE_USER_KEYWORD_PREFIX + userId;
    }

    public static String featureUserWindow(Long userId) {
        return FEATURE_USER_WINDOW_PREFIX + userId;
    }
}
