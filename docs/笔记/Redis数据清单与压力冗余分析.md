# Redis 数据清单与压力/冗余分析

> 基于代码静态分析（当前 Redis 实例未运行，无法读取实际 key）
> 分析对象：`F:\WinData\毕设qoder\mall` 全部 Java 源码
> 结论先行：**整体压力很轻，不存在严重冗余，但有 3 处值得注意的隐患**

---

## 重要前提

本次分析时 **Redis 端口 6379 处于关闭状态**（`CLOSED`），因此无法列出实例里实际存在的 key 和内存占用。以下清单完全来自**代码中定义的 key**，代表"系统运行后会产生的数据"。

如果你想看真实数据，先启动 Redis 后执行：
```bash
redis-cli -a redispass --no-auth-warning --scan        # 列出所有 key
redis-cli -a redispass --no-auth-warning DBSIZE         # key 总数
redis-cli -a redispass --no-auth-warning INFO memory    # 内存占用
```

---

## 一、Redis 数据完整清单（按用途分 5 类）

### A 类：业务缓存（String 类型，都有 TTL）

| Key 格式 | 值 | TTL | 写入方 | 代码位置 |
|---|---|---|---|---|
| `idempotent:{key}` | 订单号 | 3600s（1h） | order 服务 | `OrderService.java:196,345` |
| `o:addr:{addressId}` | 地址 JSON | 600s（10min） | order 服务 | `OrderService.java:898,914` |
| `o:shop:{shopId}` | 店铺 JSON | 300s（5min） | order 服务 | `OrderService.java:923,938` |
| `o:dishes:{shopId}:{dishIds}` | 菜品快照 JSON | 120s（2min） | order 服务 | `OrderService.java:947,965` |
| `dish:list:{shopId}` | 菜品列表 JSON | 300s（5min） | shop 服务 | `ShopService.java:37,164`、`DishService.java:107` |
| `shop:status:{shopId}` | 店铺营业状态 | 由调用方决定 | shop 服务 | `ShopService.java:130`（仅删除） |

**说明**：这些是标准的 Cache-Aside 模式——读时先查缓存，未命中回源数据库再回填。只有成功且非空的结果才写入，防止缓存穿透。

---

### B 类：秒杀数据（String 类型，核心热 key）

| Key 格式 | 值 | TTL | 用途 | 代码位置 |
|---|---|---|---|---|
| `flash:stock:{itemId}` | 剩余库存（数字字符串） | ❌ 无 | Lua 原子扣减的目标 | `RedisFlashInventory.java:29,50` |
| `flash:bought:{itemId}:{userId}` | 用户已购数量 | ❌ 无 | 限购判断（perLimit） | `RedisFlashInventory.java:30` |
| `flash:open:{itemId}` | `"1"` 表示开启 | ❌ 无 | 活动开启标记 | `RedisFlashInventory.java:31,51,63` |
| `flash:grab:{userId}:{key}` | `"1"` | ⚠️ 有（grabLogTtlMinutes，默认约 10min） | 抢购幂等去重 | `FlashGrabService.java:173-175` |

**说明**：
- `flash:stock` 是**最核心的热点 key**——所有抢购请求都打在同一个 key 上，靠 Lua 脚本保证原子扣减。
- `flash:bought` 按 `商品 × 用户` 维度累积，用于限购判断。
- 这四个 key 由 `RedisFlashInventory` 和 `FlashGrabService` 管理，是秒杀正确性的基石。

---

### C 类：GEO 地理位置（Sorted Set，无 TTL）

| Key | 值 | 用途 | 代码位置 |
|---|---|---|---|
| `geo:rider:online` | 骑手 ID + 经纬度（GEOADD） | 派单时圈选 3km 内候选骑手 | `CommonConstant.java:21`、`RedisGeoIndex.java` |

**说明**：策略 B（GeoNearestStrategy）用 `GRADIUS` 命令按距离圈选骑手。骑手上线时 `GADD`，下线时 `GREMOVE`。**没有 TTL**，依赖主动删除——如果骑手异常掉线没走下线流程，会残留脏数据。

---

### D 类：集合（Set）

| Key | 值 | 用途 | 代码位置 |
|---|---|---|---|
| `shop:paid:{shopId}` | 已支付订单号集合 | 商家待接单提醒，SADD 天然去重 | `PaidOrderNoticeService.java:25,33,40` |

---

### E 类：发布订阅（Pub/Sub 频道，不落盘）

| 频道 | 用途 | 代码位置 |
|---|---|---|
| `flash:pub:result:{userId}` | 推送抢购结果给指定用户 | `RedisFlashPushService.java:31` |
| `flash:pub:stock:{itemId}` | 推送库存变化 | `RedisFlashPushService.java:40` |

**说明**：Pub/Sub 是"发后即忘"的消息，不占持久内存。前端/WS 订阅这些频道实现实时推送。

---

## 二、压力分析：轻，但有热点

### 整体压力评估：✅ 轻

| 维度 | 评估 |
|---|---|
| key 种类 | 约 12 类，数量有限 |
| 单 key 大小 | 缓存 JSON 几 KB，库存/计数是数字，都很小 |
| 总量估算 | 缓存 key 随商品/店铺/用户数线性增长，量级几百到几千，内存占用 MB 级 |
| 中间件规模 | 毕设演示环境，远未到 Redis 瓶颈 |

**结论**：从内存和 key 数量看，**完全没有压力**。Redis 在这套系统里属于"够用且富裕"。

### 热点 key：⚠️ `flash:stock:{itemId}`

虽然总量轻，但秒杀时所有请求都打在同一个 `flash:stock` key 上：
- 这是典型的**单 key 热点**问题。
- 你的应对是**把判断和扣减合并成 Lua 脚本**——这是正确做法，因为 Redis 单线程执行脚本，天然避免了并发冲突。
- 如果未来秒杀规模扩大（多商品 + 高并发），可以考虑**库存分片**（把一个 key 拆成 N 个子 key）分散压力。目前单商品演示场景不需要。

---

## 三、冗余分析：基本没有，但有 3 处重复/隐患

### 冗余 1：`o:dishes` 与 `dish:list` —— 同一份菜品数据存两份 ⚠️

- **order 服务**存 `o:dishes:{shopId}:{dishIds}`（TTL 120s）
- **shop 服务**存 `dish:list:{shopId}`（TTL 300s）

两者都是菜品列表 JSON，内容高度重叠，只是 key 粒度和 TTL 不同：
- `o:dishes` 的 key 包含具体 dishIds，是"下单时用到的菜品快照"
- `dish:list` 是整个店铺的菜品列表，给商家端/用户浏览用

**评估**：算**轻度冗余**，但有合理性——两个服务各自缓存，避免跨服务调用。TTL 不同也反映了不同的数据新鲜度需求。**不是错误，是微服务各自缓存的正常代价**。如果要优化，可以统一缓存服务或缩短其中一个 TTL。

### 隐患 2：`flash:bought` 无清理 ⚠️

`flash:bought:{itemId}:{userId}` **没有任何删除逻辑**（代码里只有定义和写入，没有 delete）。

**后果**：
- 每次秒杀，每个参与用户都会留下一个 bought key。
- 演示环境用户少、活动少，问题不大。
- 但长期运行会累积——一个活动 1000 个用户抢，就留下 1000 个 key，且永不消失。

**建议**：活动结束时批量清理，或给 key 设一个与活动周期匹配的 TTL。

### 隐患 3：`geo:rider:online` 无 TTL ⚠️

GEO key 依赖骑手**主动下线**时删除。如果骑手进程崩溃、网络断开，没走下线流程，位置会一直残留。

**后果**：派单时可能把订单派给一个"实际上线但已离线"的骑手。

**建议**：给骑手位置加心跳机制 + TTL（如 60s 过期），定期续约；过期自动移除。

### 补充：`flash:stock` / `flash:open` 无过期

这两个 key 由 `warmup()` 写入，没有 TTL。活动结束后不会自动消失。
- 好处：数据稳定，不会被误删。
- 风险：活动下架后如果不手动清理，库存数据残留。
- 实际影响：小（活动数量有限），但建议纳入活动关闭流程统一清理。

---

## 四、总体结论

### 是否压力过大？
**否**。整体 key 数量少、体积小、TTL 合理。唯一的理论热点 `flash:stock` 已用 Lua 正确应对。演示/毕设规模下 Redis 完全无压力。

### 是否冗余严重？
**不严重**。只有菜品缓存存在轻度重复（`o:dishes` vs `dish:list`），且是微服务各自缓存的合理代价，不是设计缺陷。

### 真正值得改的 3 点（按优先级）

| 优先级 | 问题 | 建议 |
|---|---|---|
| 高 | `flash:bought` 无清理 | 活动结束批量删除，或加 TTL |
| 中 | `geo:rider:online` 无 TTL | 加心跳 + 60s 过期，防残留脏数据 |
| 低 | 菜品缓存两份 | 可接受；如优化可统一缓存服务或调整 TTL |

### 答辩话术

> "Redis 在系统中承担五类数据：业务缓存、秒杀库存与幂等、骑手 GEO 位置、待接单集合、实时推送频道。整体数据量很小，没有压力。秒杀的热点 key 通过 Lua 原子扣减应对。目前已知的改进点是部分 key（如用户购买计数、骑手位置）缺少自动过期，属于后续优化方向。"

---

## 五、如何验证真实数据（启动 Redis 后）

```bash
# 1. 列出所有 key（生产环境用 --scan，别用 KEYS *）
redis-cli -a redispass --no-auth-warning --scan

# 2. 按前缀统计数量
redis-cli -a redispass --no-auth-warning --scan | awk -F: '{print $1}' | sort | uniq -c

# 3. 查看某个 key 的 TTL
redis-cli -a redispass --no-auth-warning TTL flash:stock:11

# 4. 内存占用
redis-cli -a redispass --no-auth-warning INFO memory | grep used_memory_human

# 5. 找出没有 TTL 的 key（潜在风险）
redis-cli -a redispass --no-auth-warning --scan | while read k; do
  ttl=$(redis-cli -a redispass --no-auth-warning TTL "$k")
  [ "$ttl" = "-1" ] && echo "NO_TTL: $k"
done
```
