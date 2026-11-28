-- 一次性消费：读取 + 删除在 Redis 服务端一次执行完成，中间不会被其他命令插入。
-- 典型场景：验证码校验（取出即删，防重放）。
-- KEYS[1] 业务键；返回被删除的旧值，键不存在返回 nil。
local value = redis.call('GET', KEYS[1])
if value then
    redis.call('DEL', KEYS[1])
end
return value
