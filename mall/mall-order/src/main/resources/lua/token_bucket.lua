-- 分布式令牌桶限流（原子取令牌）
-- KEYS[1] = 桶 key（如 flash:rate:user:1001 / flash:rate:global）
-- ARGV[1] = capacity  桶容量（= 每秒速率，允许 1 秒突发）
-- ARGV[2] = rate      每秒补充令牌数
-- ARGV[3] = now       当前时间戳（毫秒，由应用传入，避免 Redis TIME 依赖）
-- ARGV[4] = permits   本次需要的令牌数（默认 1）
-- 返回：1 = 放行（已扣令牌）；0 = 拒绝（令牌不足）
--
-- 令牌桶：按 (now - lastRefill) * rate 补充，上限 capacity；
-- 全程 Lua 原子执行，杜绝多命令 read-modify-write 的并发超发。

local key      = KEYS[1]
local capacity = tonumber(ARGV[1])
local rate     = tonumber(ARGV[2])
local now      = tonumber(ARGV[3])
local permits  = tonumber(ARGV[4]) or 1

local tokens = tonumber(redis.call('HGET', key, 'tokens'))
local last   = tonumber(redis.call('HGET', key, 'ts'))
if tokens == nil then tokens = capacity end
if last == nil then last = now end

-- 按流逝时间补充令牌（向下取整到毫秒，避免负数）
local elapsed = math.max(0, now - last) / 1000
tokens = math.min(capacity, tokens + elapsed * rate)

local allowed = 0
if tokens >= permits then
    tokens = tokens - permits
    allowed = 1
end

-- 写回桶状态；TTL 设为足够长的空闲时间，避免 key 永不过期
redis.call('HSET', key, 'tokens', tokens, 'ts', now)
redis.call('EXPIRE', key, math.ceil(capacity / rate) * 2 + 10)

return allowed
