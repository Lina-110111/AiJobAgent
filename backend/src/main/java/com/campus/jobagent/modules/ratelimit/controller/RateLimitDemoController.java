package com.campus.jobagent.modules.ratelimit.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.ratelimit.annotation.RateLimit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 限流演示接口：便于答辩时压测。10 秒内同一 IP 最多访问 5 次，第 6 次起返回 429。
 */
@RestController
@RequestMapping("/api/rate-limit")
public class RateLimitDemoController {

    @GetMapping("/demo")
    @RateLimit(limit = 5, windowSeconds = 10, dimension = RateLimit.Dimension.IP)
    public Result<Map<String, Object>> demo() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "限流演示：本接口 10 秒内同一 IP 最多 5 次，第 6 次起返回 429");
        return Result.ok(data);
    }
}
