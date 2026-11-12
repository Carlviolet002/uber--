-- 秒杀原子判定：时段 / 限购 / 查库存 / 扣库存 / 记已抢 一步完成（不碰 MySQL）
-- KEYS[1] = flash:act:{activityId}:{round}    Hash  只读元信息（含 startAt/endAt/stockLimit/ttl）
-- KEYS[2] = flash:stock:{activityId}:{round}  String 剩余库存
-- KEYS[3] = flash:grab:{activityId}:{round}   Set    userId 限购名单
-- KEYS[4] = flash:tx:{activityId}:{round}     Hash   txId -> userId:now（对账 / 超时回补）
-- ARGV[1] = userId   ARGV[2] = txId
-- 返回：-1 未开始或未预热 / -2 已结束 / -3 已抢过 / -4 已抢光 / 1 获得资格

local actKey   = KEYS[1]
local stockKey = KEYS[2]
local grabKey  = KEYS[3]
local txKey    = KEYS[4]
local userId   = ARGV[1]
local txId     = ARGV[2]

-- 1) 未预热：fail-closed，绝不放行
if redis.call('EXISTS', stockKey) == 0 then
  return -1
end

-- 2) 时段校验：取 Redis 服务器时间，避免应用服务器时钟漂移
local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
local startAt = tonumber(redis.call('HGET', actKey, 'startAt') or '0')
local endAt   = tonumber(redis.call('HGET', actKey, 'endAt') or '0')
if now < startAt then return -1 end
if now > endAt   then return -2 end

-- 3) 限购：按账号维度（X-User-Id），不按浏览器 / 设备指纹
if redis.call('SISMEMBER', grabKey, userId) == 1 then
  return -3
end

-- 4) 库存判定
local stock = tonumber(redis.call('GET', stockKey) or '0')
if stock <= 0 then
  return -4
end

-- 5) 原子扣减 + 记已抢 + 记事务
redis.call('DECR', stockKey)
redis.call('SADD', grabKey, userId)
redis.call('HSET', txKey, txId, userId .. ':' .. now)

-- 首次创建时补 TTL，避免 grab / tx 永久残留
local ttl = tonumber(redis.call('HGET', actKey, 'ttl') or '3600')
if redis.call('TTL', grabKey) < 0 then redis.call('EXPIRE', grabKey, ttl) end
if redis.call('TTL', txKey)   < 0 then redis.call('EXPIRE', txKey, ttl) end

return 1
