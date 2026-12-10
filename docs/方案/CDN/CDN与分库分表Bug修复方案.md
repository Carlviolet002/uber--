# CDN + 分库分表 Bug 修复方案

> 依据：`CDN与分库分表落地排查报告.md`。本文给出每个 bug 的**具体改法**（文件 / 代码 / SQL），可直接执行。
> 状态：**方案文档，未改任何代码**。确认后按"修复顺序"逐批落地。

---

## 零、总览与修复顺序

| 批次 | 项 | 为什么这个顺序 |
|---|---|---|
| **第 1 批（P0，启用分片前必须）** | B1 → B3 → B2 | B1 不修分片根本不生效；B3 不修幂等失效；B2 不修会数据串改。B3 的 UNIQUE 依赖 B1 生效后才有意义，故先 B1 |
| **第 2 批（P0，CDN 闭环）** | C1 → C2 | nginx 没 WS 代理 / dist 没重建，CDN 模式就是坏的 |
| **第 3 批（P1，正确性与安全）** | B5 → C3 | 跨库事务、公开接口鉴权 |
| **第 4 批（P2，健壮性）** | B6~B10、C4、C5 | 脚本幂等、缓存正则与失效，不影响主链路正确 |

---

# 第一部分：分库分表

## B1【P0】profile 命名错 → 分片模式没启用

**根因**：文件叫 `application-real-sharding.yml`，Spring 认的是 profile 名 `real-sharding`；但启动写 `--spring.profiles.active=real,sharding`，它会去找 `application-sharding.yml`（不存在）→ `mall.sharding.enabled` 永远是 false。

**改法（推荐：文件改名，启动保持不变）**：
```
mall-order/src/main/resources/application-real-sharding.yml  →  application-sharding.yml
mall-chat/src/main/resources/application-real-sharding.yml   →  application-sharding.yml
```
- 启动仍用 `--spring.profiles.active=real,sharding`：`application.yml` + `application-real.yml`（redis/rabbit/nacos 等）+ `application-sharding.yml`（只放分片开关）正确叠加。
- 文件内容不用改（本来就是只放 `mall.sharding.enabled=true`）。

> 备选（不推荐）：文档改成 `--spring.profiles.active=real-sharding`，但这样 `application-real.yml` 不加载，redis/rabbit/nacos 全丢，得把 real 配置全拷一遍，容易漏。

**验证**：启动日志出现 ShardingSphere 初始化 + `sql-show: true` 打印 `Actual SQL`。

---

## B2【P0】自增 ID 跨片碰撞 → 数据串改

**根因**：分片表 `id BIGINT AUTO_INCREMENT`，4 张物理表各自自增，同 id 必然跨片重复；而 `updateById`/`selectById`/detail 按 `order_id` 查的 WHERE 只有 id（非分片键）→ ShardingSphere 全路由 4 张表 → 串改/串查。

**主方案：改用雪花 ID（一次性根治正确性）**

4 个实体把 `IdType.AUTO` 改成 `IdType.ASSIGN_ID`（MyBatis-Plus 内置雪花，无需额外依赖/配置）：

| 文件 | 改动 |
|---|---|
| `order/entity/Order.java:19` | `@TableId(value="id", type=IdType.ASSIGN_ID)` |
| `order/entity/OrderDetail.java:18` | 同上 |
| `flash/entity/FlashGrabLog.java:17` | 同上 |
| `chat/entity/ChatMessage.java:19` | 同上 |

效果：id 全局唯一 → 即使全路由 4 张表，`updateById` 也只有 1 张表命中（其余 3 张影响 0 行），`selectById` 不会串数据。**正确性彻底解决**。

DDL 处理：
- 分片表 `id BIGINT AUTO_INCREMENT` 可保留（ASSIGN_ID 显式传值时不走自增），但建议改成 `id BIGINT NOT NULL`（去掉 AUTO_INCREMENT，避免新旧混用时自增序列错乱）。
- 现有存量数据保留原 id（较小数值），新数据是雪花（19 位），共存不冲突。

**可选优化（性能，非必须）**：2 片场景全路由代价小，可先不做。若要优化，给关键按 id 操作补分片键：
- `OrderService.java:835` `selectById(orderId)` → 若上下文有 userId，改 `selectOne(eq(id).eq(userId))`
- `OrderService.java:772` `updateById(order)` → 用 `update(entity, eq(id).eq(userId))`
- detail 的 `selectList(eq(getOrderId))`（528/886）→ 加 `eq(getUserId, userId)`（detail 已冗余 user_id 列）

---

## B3【P0】分片表去掉 UNIQUE → 幂等失效

**根因**：`001_init_sharding.sql:44-45` 是普通 `KEY`，不是 `UNIQUE`；`persistOrder` 的 `catch (DuplicateKeyException)` 永远不触发；订单号随机空间仅 900，无兜底。

**改法**：`sql/sharding/001_init_sharding.sql` 的 t_order_0 定义里：
```sql
-- 改前
KEY idx_order_no (order_no),
KEY idx_uniq_token (uniq_token),
-- 改后
UNIQUE KEY uk_order_no (order_no),
UNIQUE KEY uk_uniq_token (uniq_token),
```
- 为什么单片内 UNIQUE 就够：基因法保证同一 user 的订单路由到同一片，同一 uniq_token 也落同片，**单片唯一 = 全局唯一**。

---

## B4【P1】幂等兜底查询全路由

**根因**：`selectOne(eq(uniq_token, ...))` 不带分片键 → 广播。

**改法**：**B3 修复后自然解决**——同 token 靠基因路由落同片，单片 UNIQUE 保证只有一条，`selectOne` 不再命中多行。无需额外改代码。

---

## B5【P1】@Transactional 跨 ds0/ds1 不保证原子

**根因**：`persistOrder`(@Transactional) 里写了 t_order（按 user_id 分片，奇数用户在 ds1）、t_order_status_log（`writeLog`）、t_outbox（`enqueue`），后两者没在 ds1 建表 → single 路由到 ds0 → 跨物理库，无 XA，非原子。

**推荐方案：收窄事务范围，日志/事件移出事务（工程上最合理）**

理由：写状态日志、发领域事件本来就是"辅助/最终一致"操作，不值得为它上跨库强事务。

改法（`OrderService.persistOrder`）：
```java
// 事务内只保留同片的 t_order + t_order_detail（业务原子核心）
orderDetailMapper.insertBatch(details);
// 下面两件移出事务：失败只记 warn，不影响订单成立
// writeLog(...) 和 outbox.enqueue(...) 改为在 persistOrder 返回后调用，
// 或用 self.xxx() 包一个 @Transactional(REQUIRES_NEW) 的独立小事务
```
实现二选一：
- **A（最简）**：`writeLog` 与 `outbox.enqueue` 改成 `@Transactional(propagation = REQUIRES_NEW)` 的独立方法，经 self 代理调用 → 各自独立事务，跨库失败互不影响。
- **B**：`persistOrder` 只落订单+明细并返回，`writeLog`/outbox 在 `create()` 里订单落库成功后再做。

**备选（治标）**：ds1（3307）补建 `t_outbox`、`t_order_status_log`、`t_payment_mock`、`t_review` 单表 DDL。但 single 规则默认仍走 ds0，除非配置默认数据源，不稳定，不如收窄事务干净。

---

## B6【P2】006 脚本不幂等

`sql/sharding/006_add_user_id_to_detail.sql:22` `CREATE INDEX idx_detail_user` 无判重。改法（同它上面加列的写法）：
```sql
SET @idx = (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_order_detail' AND INDEX_NAME='idx_detail_user');
SET @ddl = IF(@idx=0, 'CREATE INDEX idx_detail_user ON t_order_detail (user_id)', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;
```

---

## B7【P2】005 回滚不完整

三点补全：
1. **ds1 数据**：005 只合并了 `t_order_0`，需先在 3307 把 `t_order_1` 导出（同 004 反向），再插入源库 `t_order`；
2. **order_no 还原**：003/004 迁移时重写了订单号末位，回滚无法从订单号反推原始随机位 → 迁移前必须 `CREATE TABLE t_order_bak AS SELECT ...` 备份原始 order_no；回滚从 bak 还原；
3. **detail id**：003 的 `INSERT INTO t_order_detail_0` 没保留原 id（用了新自增），回滚写回原表会错位 → 003 改成显式带 `id` 列插入。

---

## B8【P2】广播表 AUTO_INCREMENT 双实例分裂

**根因**：`t_chat_session`/`t_chat_session_member` 用 AUTO_INCREMENT，两实例独立计数 → `session_id` 指向错乱。

**改法**：`ChatSession`、`ChatSessionMember` 实体 `IdType.AUTO → IdType.ASSIGN_ID`（同 B2），或 `SessionService.create` 用项目已有的 `SnowflakeIdGenerator.nextId()` 显式赋值。

---

## B9【P2】算法取模不一致

`OrderGeneShardingAlgorithm.java:42` 用 `toLong(v) % 2`（负数得 -1），生成端用 `Math.floorMod`（恒 0/1）。统一改：
```java
result.add(routeByMod(availableTargetNames, Math.floorMod(toLong(v), 2)));
```
并在 `OrderGeneShardingAlgorithmTest` 加一个负数用例。

---

## B10【P2】detail 声明了不存在的 order_no 列

`sharding-order.yaml:39` 给 `t_order_detail` 声明 `shardingColumns: user_id, order_no`，但 `OrderDetail` 没有 order_no。**必须保持与 t_order 算法一致（绑定表要求）**，两个选择：
- **A（推荐）**：给 `t_order_detail` 冗余 `order_no` 列（跟 user_id 一样冗余），彻底一致；
- **B（最小改动）**：保持现状不动（查 detail 时不会带 order_no 条件，实际不触发），在 yaml 加注释说明。

---

# 第二部分：CDN

## C1【P0】nginx 无 /ws 代理

**改法**：`config/nginx/mall-flash-cdn.conf` 的 server 块内、`location /` 之前加：
```nginx
location /ws/ {
    proxy_pass http://mall_gateway;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header Host $host;
    proxy_read_timeout 3600s;
}
```
> 不加这段，`useFlashWs.js` 连 `:8086/ws/flash` 会被 `location /` 回退成 index.html，WS 握手失败，库存永远显示 total。

---

## C2【P0】前端 dist 未重建

**改法**：
```bash
cd mall/mall-h5 && npm run build
# 验证新产物确实含新逻辑
grep -rl "flashMenu\|/api/flash/menu" dist/ && echo "OK: dist 已含 flashMenu"
```
确认 dist 更新后（mtime 变新）再启动 nginx 8086。

---

## C3【P1】/api/flash/menu 需 JWT，公开缓存站不住

**推荐改法（让菜单真正公开可缓存）**：
1. `FlashController` 的 `/menu` 方法**去掉 `requireUser(roles)`**（菜单是公开商品信息，不含用户数据）；
2. 网关白名单 `application.yml:65` 加 `/api/flash/menu`（real 的 `application-real.yml` 同步加）。
3. 抢购类 `/grab`、`/grab/result` 仍保留 `requireUser` 不动。

> 这样未登录用户也能看菜单、nginx 能正常 200 缓存预热，CDN 收益真实成立。
> 若不想动鉴权，就退而求其次：保持 requireUser，但答辩口径改成"登录用户预热缓存"，别宣称"完全公开"。

---

## C4【P2】禁缓存正则不命中

`mall-flash-cdn.conf:62` 正则要求尾斜杠。改：
```nginx
location ~ ^/api/flash/(items|grab|activities)(/|$) {
    proxy_pass http://mall_gateway;
    add_header Cache-Control "no-store" always;
}
```
让专属 no-store 块真正命中，不依赖兜底。

---

## C5【P2】缓存陈旧窗口最大 5 分钟

`proxy_cache_use_stale error timeout updating`（L54）会在回源失败时返回最长 5 分钟的旧内容。改法：
- 二选一：去掉 `updating`（保留 error timeout），把最坏窗口压回 30s；
- 或改价/上下架时主动 purge（`proxy_cache_purge` + 内部刷新接口），复杂度更高。

毕设阶段推荐前者（去掉 updating），简单且够用。

---

## 三、验证清单（修完自测）

| 项 | 验证方式 |
|---|---|
| B1 | 启动加 `real,sharding`，日志出现 ShardingSphere + `Actual SQL: ds0/ds1` |
| B2/B3 | 同一 idemtoken 连发两次，第二次返回同一订单（无重复插入）；查不同 id 订单不串 |
| B5 | 故意让 writeLog 抛异常，订单仍成立（辅助操作失败不影响主链路） |
| C1 | 浏览器 WS 连 `ws://localhost:8086/ws/flash?token=...` 能收到库存推送 |
| C2 | `curl -I http://localhost:8086/` 返回新 hash 的 js；`X-Cache-Status` 出现 MISS→HIT |
| C3 | 未登录 `curl http://localhost:8086/api/flash/menu?activityId=1` 返回 200 |
| 全部 | `mvn clean test -pl mall-order,mall-chat -am` 全绿 + 35 项冒烟 |

---

## 四、一句话总结

> **分片三连（B1 改名 / B3 恢复 UNIQUE / B2 雪花 ID）是"开分片前必做"，做完数据正确性和幂等才成立；CDN 两端（C1 补 WS 代理 / C2 重建 dist）是"CDN 能用"的底线；其余是健壮性打磨。**
