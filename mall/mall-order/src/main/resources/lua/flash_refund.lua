-- 幂等回补：只有该 txId 的资格记录被成功移除，才加回库存并撤销限购
-- KEYS[1] = flash:tx:{itemId}:{round}     Hash  txId -> userId:now
-- KEYS[2] = flash:grab:{itemId}:{round}   Set   userId 限购名单
-- KEYS[3] = flash:stock:{itemId}:{round}  String 剩余库存
-- ARGV[1] = txId
-- 返回 1 真的回补了 / 0 已回补过（或不存在的 txId），保证重复执行不重复加库存

local txKey   = KEYS[1]
local grabKey = KEYS[2]
local stockKey = KEYS[3]
local txId    = ARGV[1]

local rec = redis.call('HGET', txKey, txId)
if not rec then
  return 0
end

if redis.call('HDEL', txKey, txId) == 1 then
  redis.call('INCR', stockKey)
  local userId = string.match(rec, '^([^:]+)')
  if userId then
    redis.call('SREM', grabKey, userId)
  end
  return 1
end
return 0
