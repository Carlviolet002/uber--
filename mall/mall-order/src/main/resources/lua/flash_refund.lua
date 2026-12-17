-- 神抢手库存回补（退款 / 落单失败）
-- KEYS[1] = flash:stock:{itemId}   KEYS[2] = flash:bought:{itemId}:{userId}
-- ARGV[1] = num
-- 返回：回补后的可用库存

local num = tonumber(ARGV[1])
if KEYS[3] and redis.call('EXISTS', KEYS[3]) == 1 then return 0 end
local stock = tonumber(redis.call('GET', KEYS[1]))
if not stock or not num or num <= 0 then return -1 end
if KEYS[3] and tonumber(redis.call('GET', KEYS[2]) or '0') < num then return -1 end
redis.call('INCRBY', KEYS[1], num)

local bought = tonumber(redis.call('GET', KEYS[2]) or '0')
local after = bought - num
if after < 0 then after = 0 end
redis.call('SET', KEYS[2], tostring(after))
if KEYS[3] then redis.call('SET', KEYS[3], '1') end
return stock + num
