-- 固定窗口限流（网关限流的应用内等价实现）
-- KEYS[1] = 限流计数键
-- ARGV[1] = 窗口内允许的最大次数（限流阈值）
-- ARGV[2] = 统计窗口长度（秒）
-- 返回：1 = 放行；0 = 已超限

local current = redis.call('INCR', KEYS[1])
if current == 1 then
    -- 首次访问才设置过期时间，保证窗口结束后键自动清除，不会永久计数
    redis.call('EXPIRE', KEYS[1], ARGV[2])
end

if current > tonumber(ARGV[1]) then
    return 0
end
return 1
