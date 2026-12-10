# CDN 边缘节点 + 分库分表 落地排查报告

> 排查日期：2026-12-03 ｜ 方式：实际 ls / 读源码 / javap 验证 jar / 时间比对，**未采信文档自述**。
> 两条线各由独立探索任务深挖，关键结论我逐条交叉验证过。
> 一句话结论：**两条线都"代码层面部分落地"，但都存在致命断点——CDN 端到端没闭环（3 个断点），分库分表的分片模式按文档启动根本没启用（profile 命名错），且启用后有幂等失效、数据串改风险。**

---

## 第一部分：CDN 边缘节点

### 1.1 落地状态总表

| 计划项 | 状态 | 证据 |
|---|---|---|
| 原 MVP `deploy/nginx/mall-cdn.conf` + 4 个 shop GET 缓存 | ❌ 未落地 | 无 `deploy` 目录；实际配置在 `config/nginx/mall-flash-cdn.conf` |
| nginx 8086 + 静态资源 1 年强缓存 + X-Cache-Status | ✅ 已落地 | `mall-flash-cdn.conf` L29/L40-44/L37 |
| 缓存 `/api/flash/menu` 30s，key 排除 Authorization | ✅ 已落地 | L49-58（L52 key 不含 token，正确） |
| `/api/flash/items` 禁缓存 | ⚠️ 部分 | L62 正则要求尾斜杠，实测不命中；靠 L71 兜底块 `no-store`，功能正确但语义不符 |
| 秒杀菜单动静分离后端（FlashMenuVO / `/flash/menu` / WS 订阅即推） | ✅ 已落地 | `FlashMenuVO.java`、`FlashController.java:59-65`、`FlashWsHandler.java:77-84` |
| 前端静态菜单 + WS 库存（Home.vue / FlashSalePopup.vue / useFlashWs.js） | ✅ 已落地 | 源码 mtime 2026-11-30，代码齐全 |
| 网关白名单拆分公开接口 | ❌ 未落地 | `application.yml:65` 仍仅 3 个登录接口 |
| 前端 `dist` 重建 | ❌ **未落地（致命）** | `dist/index.html` mtime **11-18**，源码 **11-30**；dist 中 grep 无 `flashMenu` |
| nginx `/ws` 代理 | ❌ **未落地（致命）** | 配置文件无 `location /ws`，3 个 proxy_pass 都是 `/api` |
| 图片资源 CDN / vite baseURL | ❌ 未落地/无对象 | 源码无图片引用，无 `public/` 目录 |

### 1.2 CDN 线的 Bug 清单

| # | 级别 | Bug | 影响 | 修复建议 |
|---|---|---|---|---|
| C1 | 🔴 致命 | **nginx 无 `/ws` 代理**：`/ws/flash` 被 `location /` 当 SPA 回退成 index.html，WS 握手失败 | 库存永远停在"乐观占位=total"，用户看到"有货"却抢不到——正是要避免的场景 | 加 `location /ws/ { proxy_pass http://mall_gateway; proxy_http_version 1.1; proxy_set_header Upgrade $http_upgrade; proxy_set_header Connection "upgrade"; }` |
| C2 | 🔴 致命 | **前端 dist 未重建**：nginx serve 的是 11-18 旧版，没有 flashMenu 逻辑 | 启动 nginx 8086 也跑的是旧前端，动静分离形同虚设 | `cd mall-h5 && npm run build`，确认 dist 含 `flashMenu` 再启动 |
| C3 | 🟠 高 | **`/api/flash/menu` 需 JWT**：`FlashController` 有 `requireUser`，网关白名单没它 | 未登录 401（proxy_cache_valid 只缓存 200）→ 只有登录用户访问过才能预热缓存，"公开 GET 上 CDN"站不住 | 要么加白名单 + 去 requireUser（真公开），要么改答辩口径 |
| C4 | 🟡 中 | L62 正则 `^/api/(flash/(items\|grab\|activities)\|...)/` 要求尾斜杠，实际不命中 | 靠兜底块侥幸 no-store；后续在兜底块加缓存会直接踩雷 | 改成 `location ~ ^/api/flash/(items\|grab\|activities)(/\|$)` |
| C5 | 🟡 中 | 无缓存主动失效；`proxy_cache_use_stale error timeout updating` 在回源失败时可返回 5 分钟内旧内容 | 改价/上下架后菜单最坏陈旧 5 分钟 | 加主动 purge，或去掉 use_stale updating 把窗口压回 30s |

**已正确处理（无需改）**：带 token 的 GET 不会被按 token 分 key（L52 key 不含 Authorization）；`/api/shop/list` 经纬度不会 key 爆炸（实际不缓存任何 shop GET）；nginx 8086 与网关 8080 无冲突，路由前缀正确。

---

## 第二部分：分库分表

### 2.1 落地状态总表

| 计划项 | 状态 | 证据 |
|---|---|---|
| 依赖 5.4.1 + jaxb 三件套 | ✅ 已落地 | 父子 pom，`mvn dependency:tree` BUILD SUCCESS |
| 分片配置类 + 双 yaml + sharding profile | ✅ 代码已落地 | 两个 `ShardingDataSourceConfig.java`、`sharding-{order,chat}.yaml` |
| 精准路由算法 + 7 单测 | ✅ 已落地 | `OrderGeneShardingAlgorithm.java`，7 用例全过 |
| 迁移脚本 001~006 | ✅ 已落地 | `sql/sharding/` 6 个文件 |
| 编译 + 单测 | ✅ 通过 | 26 个单测全绿 |
| **分片模式启动入口** | ❌ **未落地（致命）** | profile 命名错误，见 B1 |
| 3307 实例 / 真实迁移 / 压测 | ❌ 未执行（红线） | 本机仅 3306 |
| 分布式 ID（替代 AUTO_INCREMENT） | ❌ 未落地 | 仍是 `IdType.AUTO`，见 B2 |

### 2.2 分库分表的 Bug 清单

| # | 级别 | Bug | 影响 | 修复建议 |
|---|---|---|---|---|
| **B1** | 🔴 致命 | **profile 命名错**：文件是 `application-real-sharding.yml`（profile 名 `real-sharding`），但文档/启动写 `real,sharding`（加载 `application-sharding.yml`，不存在） | `mall.sharding.enabled=true` 永远读不到 → **分片模式根本没启用**，整个改造等于没做 | 重命名为 `application-sharding.yml`，启动用 `real,sharding`；或文档改 `--spring.profiles.active=real-sharding` 并补齐 real 配置 |
| **B2** | 🔴 致命 | **自增 ID 跨片碰撞**：分片表 `id BIGINT AUTO_INCREMENT`，4 张物理表独立序列；大量 `updateById`/`selectById`/`selectList(order_id)` 的 WHERE 只有 id（非分片键）→ ShardingSphere 全路由 | 改一笔订单状态会同时 UPDATE 另外 3 张表同 id 的订单；查详情串出其他用户数据 | 所有按 id 的操作补 `user_id` 条件，或改雪花 ID 让跨片 id 不碰撞 |
| **B3** | 🔴 致命 | **分片表去掉 UNIQUE**：`idx_order_no`/`idx_uniq_token` 是普通 KEY，幂等 catch `DuplicateKeyException` 永不触发；订单号随机空间仅 900 | 重复 idempotentKey 静默插重复订单；同毫秒碰撞无约束兜底；`selectOne` 可能抛 `TooManyResultsException` | 分片表恢复 `UNIQUE(order_no)`/`UNIQUE(uniq_token)`（单片内唯一即可满足基因路由） |
| **B4** | 🟠 高 | **幂等兜底查询全路由**：`selectOne(eq(uniq_token, ...))`，uniq_token 非分片键 | 不同 user 复用同一 token 时两片各插一条，兜底查命中多行报错 | 同 B3，靠单片 UNIQUE + 基因路由保证 |
| **B5** | 🟠 高 | **@Transactional 跨 ds0/ds1 不保证原子**：t_order 按 user_id 分片（奇数在 ds1），但 t_outbox/t_order_status_log 未在 ds1 建表 → single 路由到 ds0 | 跨物理库事务是 best-effort，一步失败即部分落库 | ds1 补齐单表 DDL，或把 outbox/log 纳入广播规则 |
| B6 | 🟡 中 | 006 脚本 `CREATE INDEX` 无 IF NOT EXISTS，与"幂等"注释矛盾 | 重复执行报 `Duplicate key name` | 加 information_schema 判断 |
| B7 | 🟡 中 | 005 回滚不完整：只合并 t_order_0，不还原被重写的 order_no，detail 新 id 写回错乱 | 回滚后数据不一致 | 补全 ds1 合并 + order_no 还原 |
| B8 | 🟡 中 | 广播表 `AUTO_INCREMENT` 双实例分裂；`findOrCreate` 靠 JVM synchronized | 两实例自增不一致导致 member.session_id 指向错误；多实例并发建重复群 | 广播表 id 改用雪花 ID |
| B9 | 🔵 低 | 算法用 `v % 2`（负数得 -1）vs 生成用 `Math.floorMod`（恒 0/1），不一致 | 当前雪花 ID 是正数不触发；单测未覆盖负数 | 统一用 `Math.floorMod` |
| B10 | 🔵 低 | `t_order_detail` 声明 `shardingColumns: user_id, order_no`，但实体无 order_no 列 | 配置脆弱 | 改成只声明 user_id（需配合算法兼容） |

### 2.3 已确认无问题的点（排除误报）

- 5.4.1 API 用法、`- !BROADCAST` 独立规则、CLASS_BASED + COMPLEX 配置、jaxb 三件套：javap 验证 + 测试通过，正确。
- bindingTables 两表算法一致、actualDataNodes 与算法返回值匹配、routeByMod 后缀匹配不会误判 ds1/t_order_1。
- 003/004 迁移脚本列数（34 列）与顺序匹配。
- SERVER__PORT 注入问题不存在（Spring Boot 3.2 映射的是 SERVER_PORT 单下划线）。
- 秒杀链路：Lua Redis 键、DB 按 user_id 分片、MQ 落单、WS 按 userId 推送，全链路一致。

---

## 第三部分：总体判断与建议

### 两条线的共同问题
1. **都是"代码写了但没闭环"**：CDN 差前端 dist 重建和 WS 代理；分片差 profile 命名和启动入口。
2. **都没经过真实运行验证**：CDN 没起过 nginx；分片没起过 3307、没跑过迁移，所以运行期 bug（JAXB、广播表、profile）之前全没暴露。
3. **git 未提交**：8 个 CDN 新文件、分库分表所有改动都是 untracked/modified，换机器或回滚即丢。

### 修复优先级（建议，尚未执行）
1. **P0**：修 B1 profile 命名 → 否则分片改造完全没生效
2. **P0**：修 B2 自增 ID + B3 UNIQUE → 否则启用分片后数据会串改、幂等失效
3. **P0**：修 C1 nginx WS 代理 + C2 前端 dist 重建 → 否则 CDN 模式库存显示错误
4. **P1**：B5 跨库事务、C3 公开接口鉴权
5. **P2**：B6/B7/B8 脚本幂等与回滚、C4/C5 缓存正则与失效

### 交付说明
本报告是**排查结果**，未修改任何代码/配置。是否需要我按上述优先级修复，请你确认——尤其 B1/B2/B3 属于"启用分片前必须先修"的级别，否则分片模式一开就会出数据问题。
