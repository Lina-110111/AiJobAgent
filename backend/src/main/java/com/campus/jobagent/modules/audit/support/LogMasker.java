package com.campus.jobagent.modules.audit.support;

import java.util.regex.Pattern;

/**
 * 日志脱敏工具：参数里的密码、令牌、验证码不能明文入库/落盘。
 */
public final class LogMasker {

    private static final String[] SENSITIVE_KEYS = {
            "password", "passwd", "pwd", "oldPassword", "newPassword",
            "token", "accessToken", "refreshToken", "secret", "authorization",
            "captcha", "captchaCode", "imageCaptchaId", "clickCaptchaId", "clickCaptcha",
            "smsCode", "emailCode", "code"
    };

    private static final Pattern SENSITIVE_PATTERN = buildPattern();

    private LogMasker() {
    }

    private static Pattern buildPattern() {
        StringBuilder keys = new StringBuilder();
        for (int i = 0; i < SENSITIVE_KEYS.length; i++) {
            if (i > 0) {
                keys.append('|');
            }
            keys.append(Pattern.quote(SENSITIVE_KEYS[i]));
        }
        // 同时覆盖字符串、数字/布尔与数组三种值，避免 "clickCaptcha":[1,2] 这类漏网或破坏 JSON 结构
        return Pattern.compile(
                "\"([^\"]*(?:" + keys + ")[^\"]*)\"\\s*:\\s*(?:\\[[^\\]]*\\]|\"[^\"]*\"|[^,}\\]\\s]+)",
                Pattern.CASE_INSENSITIVE);
    }

    /**
     * 对 JSON 文本做敏感字段脱敏；非 JSON 文本原样返回。
     */
    public static String mask(String json) {
        if (json == null || json.isEmpty()) {
            return json;
        }
        return SENSITIVE_PATTERN.matcher(json).replaceAll("\"$1\":\"******\"");
    }

    /**
     * 截断文本，避免日志字段超长。
     */
    public static String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }
}
