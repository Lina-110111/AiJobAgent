package com.campus.jobagent.modules.redis.dto;

/**
 * 库存扣减结果。
 *
 * @param success   是否扣减成功
 * @param message   结果说明
 * @param remaining 扣减后的剩余库存，失败时为 -1
 * @param attempts  乐观锁/分布式锁实际尝试次数，1 表示一次成功
 */
public record DeductResult(boolean success, String message, int remaining, int attempts) {

    public static DeductResult ok(int remaining, int attempts) {
        return new DeductResult(true, "扣减成功", remaining, attempts);
    }

    public static DeductResult fail(String message) {
        return new DeductResult(false, message, -1, 0);
    }
}
