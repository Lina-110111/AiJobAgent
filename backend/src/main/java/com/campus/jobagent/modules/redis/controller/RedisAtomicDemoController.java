package com.campus.jobagent.modules.redis.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.modules.redis.dto.DeductResult;
import com.campus.jobagent.modules.redis.service.RedisAtomicService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Redis 原子性演示接口（答辩用）：库存扣减的四种写法对照。
 *
 * <p>strategy 取值：{@code naive}（反例，先查后改）、{@code watch}（WATCH + MULTI/EXEC）、
 * {@code lua}（Lua 脚本）、{@code lock}（Redisson 分布式锁）。
 */
@Tag(name = "Redis 原子性演示", description = "单命令 / 事务 / Lua / 分布式锁 四种方案对照")
@RestController
@RequestMapping("/api/redis/atomic")
@RequiredArgsConstructor
public class RedisAtomicDemoController {

    private final RedisAtomicService redisAtomicService;

    @Operation(summary = "初始化演示库存")
    @PostMapping("/init")
    public Result<Map<String, Object>> init(@RequestParam(defaultValue = "100") int stock) {
        if (stock < 0) {
            return Result.fail(ResultCode.PARAM_INVALID, "库存不能为负数");
        }
        redisAtomicService.initStock(stock);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("key", RedisAtomicService.DEMO_STOCK_KEY);
        data.put("stock", stock);
        return Result.ok("库存已初始化", data);
    }

    @Operation(summary = "查看当前演示库存")
    @GetMapping("/stock")
    public Result<Integer> stock() {
        return Result.ok(redisAtomicService.currentStock());
    }

    @Operation(summary = "扣减一次库存：strategy=naive|watch|lua|lock")
    @PostMapping("/deduct")
    public Result<DeductResult> deduct(@RequestParam String strategy,
                                       @RequestParam(defaultValue = "1") int qty) {
        if (qty <= 0) {
            return Result.fail(ResultCode.PARAM_INVALID, "扣减数量必须大于 0");
        }
        DeductResult result = switch (strategy.toLowerCase()) {
            case "naive" -> redisAtomicService.deductWithoutAtomic(qty);
            case "watch" -> redisAtomicService.deductByWatch(qty);
            case "lua" -> redisAtomicService.deductByLua(qty);
            case "lock" -> redisAtomicService.deductByLock(qty);
            default -> null;
        };
        if (result == null) {
            return Result.fail(ResultCode.PARAM_INVALID, "strategy 只能是 naive / watch / lua / lock");
        }
        return Result.ok(result);
    }

    @Operation(summary = "并发热点对比：反例 / Lua / Redisson 锁 三轮压测")
    @PostMapping("/benchmark")
    public Result<Map<String, Object>> benchmark(@RequestParam(defaultValue = "20") int stock,
                                                 @RequestParam(defaultValue = "100") int threads,
                                                 @RequestParam(defaultValue = "1") int qty) {
        if (stock < 0 || qty <= 0 || threads <= 0 || threads > 500) {
            return Result.fail(ResultCode.PARAM_INVALID, "参数需满足：stock>=0、qty>0、0<threads<=500");
        }
        return Result.ok(redisAtomicService.benchmark(stock, threads, qty));
    }

    @Operation(summary = "演示 WATCH 遇冲突后整个事务放弃执行")
    @GetMapping("/watch-demo")
    public Result<Map<String, Object>> watchDemo() {
        return Result.ok(redisAtomicService.watchAbortDemo());
    }
}
