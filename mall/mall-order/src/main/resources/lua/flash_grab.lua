-- 神抢手原子抢购
-- KEYS[1] = flash:stock:{itemId}   实时可用库存
-- KEYS[2] = flash:bought:{itemId}:{userId}  该用户已购数量
-- ARGV[1] = num   ARGV[2] = perLimit   ARGV[3] = open(1/0)
-- 返回：剩余库存(>=0) 成功；-1 库存不足；-2 超过限购；-3 活动未开启

if ARGV[3] ~= "1" or (KEYS[3] and redis.call('GET',KEYS[3]) ~= '1') then
  return -3
end

local stock = tonumber(redis.call('GET', KEYS[1]) or '0')
local bought = tonumber(redis.call('GET', KEYS[2]) or '0')
local num = tonumber(ARGV[1])
local lim = tonumber(ARGV[2])

if stock < num then
  return -1
end
if bought + num > lim then
  return -2
end

if KEYS[4] then
  redis.call('ZADD', KEYS[4], ARGV[5], ARGV[4])
end
redis.call('DECRBY', KEYS[1], num)
redis.call('INCRBY', KEYS[2], num)
return stock - num
