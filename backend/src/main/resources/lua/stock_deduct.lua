-- 原子扣减库存：判断库存是否充足 + 扣减，在同一个脚本内完成，避免"先查后改"被并发插入。
-- KEYS[1] 库存键；ARGV[1] 扣减数量。
-- 返回：>=0 扣减后的剩余库存；-1 库存不足；-2 库存键不存在。
local current = tonumber(redis.call('GET', KEYS[1]))
if current == nil then
    return -2
end

local qty = tonumber(ARGV[1])
if current < qty then
    return -1
end

return redis.call('DECRBY', KEYS[1], qty)
