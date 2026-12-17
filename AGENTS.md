# AGENTS.md — mall 外卖平台（毕业设计）项目上下文

> 面向后续在本仓库工作的 AI Agent。本文件只写"读了代码才能确认"的事实与踩过的坑，
> 详细历史决策见 `.workbuddy/memory/MEMORY.md` 与 `docs/INDEX.md` 指向的主题文档。

## 1. 项目是什么

`F:\WinData\毕设qoder` 是「类美团外卖平台」毕业设计：Spring Boot 3 多模块微服务，
核心卖点是**派单调度算法**，外围叠加了秒杀（神抢手）、分库分表、nginx 模拟 CDN、
STOMP 群聊、Outbox 事件驱动等工程化能力。

⚠️ 不要按黑马点评 / 苍穹外卖的套路理解这个项目，业务模型是外卖（用户/商家/骑手/管理端四端）。

## 2. 模块与端口

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `mall-common` | — | 共享库：`cache / config / constant / discovery / dto / event / exception / geo / id / jwt / resilience / result / util` |
| `mall-gateway` | 8080 | Spring Cloud Gateway，JWT 全局过滤器 + 白名单，`/api/**` StripPrefix=1 转发 |
| `mall-user` | 8081 | 登录注册、用户资料、多端位掩码 `roles`、站内消息 |
| `mall-shop` | 8082 | 店铺、商品、支付回调 |
| `mall-order` | 8083 | 下单/支付/订单状态机、Outbox、神抢手秒杀、`/ws/**` 推送 |
| `mall-dispatch` | 8084 | 派单调度：策略 A/B/C、批量匈牙利指派、骑手状态与位置 |
| `mall-chat` | 8085 | STOMP over WS 群聊（一单一群） |
| `mall-sim` | — | 仿真引擎，用于对比派单策略 |
| `mall-h5` | 5173/8086 | Vue3 + Vant + Pinia + Vite 单页移动端（750px 设计稿） |

外部依赖端口：MySQL 3306（biz，普通业务）/ 3307（ds0，秒杀）/ 3308（ds1，秒杀）/ 3309（single，全业务单库）、Nacos 8848、Redis 6379、
RabbitMQ 5672、nginx 8086（CDN + 静态站 + WS 代理）。

## 3. 技术栈与版本锁定

Java 21 · Spring Boot 3.2.5 · Spring Cloud 2023.0.2 · Spring Cloud Alibaba 2023.0.1.2 ·
MyBatis-Plus 3.5.5（**boot3 starter**）· jjwt 0.12.5 · Resilience4j 2.1.0 ·
ShardingSphere 5.5.2 · H2 / MySQL 8 · Redis · RabbitMQ（x-delayed-message 插件）· Nacos · nginx 1.20.2。

三个不要动的版本约束（改了会直接起不来）：

1. **ShardingSphere 必须是 5.5.2 的 `shardingsphere-jdbc` 聚合包**。5.4.x 锁 snakeyaml 1.33，
   而 Boot 3.2.5 需要 snakeyaml 2.2，两边 API 不兼容 → 分片启动 `NoSuchMethodError`。
2. **Java 21 没有内置 JAXB**，pom 里显式引了 `jaxb-api` / `jaxb-impl` / `jaxb-core`，别当冗余依赖删掉。
3. **dispatch 的 fat jar 是 `mall-dispatch-0.0.1-SNAPSHOT-exec.jar`**，普通 jar 是瘦包没有主类。

## 4. 双模运行（mock / real）

每份 `application.yml` 默认 `spring.profiles.active=mock`：H2 内存库、不连 Nacos/Redis/MQ，
服务间直连 `localhost:808X`，开箱即可单模块起。

`application-real.yml` 切到真中间件：`--spring.profiles.active=real`；网关的 `lb://mall-xxx`
走 Nacos 服务发现（开关 `mall.services.use-nacos`，失败回退固定 URL）。
`--spring.profiles.active=real,sharding` 再叠加分库分表（需要 3306、3307、3308，切换前须确认已迁移）。

`mall.mock.enabled` 驱动的双 bean 设计是本项目的骨架约定：`CacheService` / `GeoIndex` /
`EventPublisher` / `ServiceEndpointResolver` 都有 Mock 与真实两套实现。
**新增任何中间件依赖，必须同时提供 mock 实现**，否则 mock 模式直接起不来。

## 5. 构建与启动

所有 Maven 命令的工作目录是 `mall/`，本机仓库已离线可用：

```powershell
cd F:\WinData\毕设qoder\mall
mvn -o clean package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway,mall-chat -am -Dmaven.repo.local=F:/WinData/vscode/maven3.9.9/local-maven-repository
```

单模块 `spring-boot:run` 之前必须先 `mvn -o install -DskipTests -pl mall-common -am`。

一键启动（仓库根目录，用户平时用的就是这份）：

```
start-real.cmd             # 默认 real,sharding，三个数据库缺一即停止
start-real.cmd sharding    # 同上，普通交易 3306，秒杀交易 3307/3308
start-real.cmd single      # 全部 MySQL 业务只走 3309，空库依次用 deploy/biz-init.sql、SQL 021
start-real.cmd check       # 只体检，不启动任何东西
```

启动顺序固定为 user → shop → order → dispatch → chat → gateway（下游先起），
最后拉 nginx 8086。日志落 `mall/<服务>/logs/`。

## 6. 验收脚本

```powershell
node mall\scripts\smoke-real.mjs        # 主验收：经网关 8080 跑 35 项，目标 35/35
node mall\scripts\verify-3roles.mjs     # 三类账号权限
node mall\scripts\verify-idempotency.mjs # 幂等链路
```

JMeter 压测：`mall/scripts/bench.jmx` + `run-bench.cmd`，目标地址填 `http://localhost:8080`。

多用户（用户池）压测：`mall/scripts/run-bench-pool.cmd 200 20 120`，配套 `bench-pool.jmx`；
token 由 `prepare-pool.mjs` 批量注册+登录写入 `pool-users.csv`（用户名/密码/token/userId 四列）。
只有池内账号轮转才能绕开秒杀 per-user 限流（默认 5/s）并让订单分散到不同分片，单用户版做不到。

⚠️ `smoke-real.mjs` **不覆盖分库分表**；且当 `dispatch.mode=auto` 时骑手会被自动抢单，
手动 `grab` 返回 403，验收必须切 manual。

种子账号：`admin/admin123`、`user1/user123`、`shop1/shop123`、`rider1/rider123`。

## 7. 关键机制（改之前先读对应文档）

- **鉴权与多端分流**：网关 JWT 校验 + 白名单（`/api/user/login`、`/api/flash/menu`、`/actuator/**` 等）；
  用户角色用位掩码 `t_user.roles`（USER=1/SHOP=2/RIDER=4/ADMIN=8）。
- **下单三段式 + Outbox**：业务表与 outbox 同事务落库，`@Scheduled` 再投递到 MQ，按至少一次语义处理，需验证确认和重试。
- **幂等**：`uniq_token` 唯一索引 + Redis 锁，六类场景链路见 `docs/方案/可靠性/幂等六类场景链路详解.md`。
- **订单状态机**：RabbitMQ `x-delayed-message`（`x.order.delay`）做延迟关单，`mall.order.mq-timeout=false` 可回退扫描器。
- **派单**：策略 A/B/C，`GeoNearestStrategy` + 匈牙利批量指派，权重可由 `t_dispatch_config` 热覆盖；
  `dispatch.mode=auto` 约 250ms 自动抢单。
- **神抢手秒杀**：Redis + Lua 原子扣减/回补、MQ 异步落单、WS 推送、令牌桶限流、对账任务。
- **分库分表**：隔离三库功能复验通过，原库历史数据尚未切流。3306 普通交易槽 4，秒杀槽由 TradeRoute.slot 与 trade_migration.flash_slot 同步计算。小整数按 4 取模，雪花 ID 折叠序列、节点与时间戳位，库 ds(s%2)，表后缀 s/2 取整。旧分片需迁移后才能使用新规则。
  21 位新订单号为 14 位时间戳 + 0 + 5 位序列 + 1 位交易槽。旧号查询兼容全路由，写入按 route_slot 定位。
  ShardingSphere 编程式配置使用 TradeAlgorithm，单表显式列入 biz，避免旧同名表被自动发现。新表见 SQL 017/018。
  对照模式 real,single 关闭分片，只连接 3309。普通和秒杀订单共用 t_order，route_slot 仅标识业务及统计分组。切换前隔离测试活动、缓存和 MQ。
  未经单独确认不执行数据库迁移。现存数据库与运行中的 jar 不代表新源码状态。
- **聊天**：会话键只有 `order_id`，`t_chat_session_member` 存成员与已读游标，接单后自动入群。
- **CDN**：nginx 8086 缓存 `/api/flash/menu`（首次 MISS、二次 HIT），同时托管 `mall-h5/dist` 并代理 `/ws`。

## 8. 改动红线（都是实际踩过的坑）

- **jar 文件锁**：重新打包前先停对应的 java 进程，否则 `clean` 删不掉 jar。
- **`SERVER__PORT` 环境变量**会被 Spring 绑成 `server.port`，启动前必须 `set SERVER__PORT=`，端口显式传 `--server.port=808X`。
- **中文乱码**：`.cmd` 里先 `chcp 65001`，java 加 `-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8`。
- **端口探测**：Windows `netstat` 看不到 Docker/WSL 转发的 LISTENING（3307/3308/3309/6379/5672），
  必须 `netstat` + `docker ps --format "{{.Ports}}"` 双探测；PowerShell 的 `TcpClient.ConnectAsync()` 探测不可靠。
- **`.cmd` 必须 CRLF 无 BOM**，用 LF 写会让 `goto` 失效并无限重跑。
- **`read` 是保留字**：聊天实体属性用 `isRead`（列 `is_read`），VO 里才保留 API 字段 `read`。
- **19 位雪花 ID 下发前端必须转 String**（`ToStringSerializer`），前端比较大小用长度+字典序。
- **表结构变更后必须重启 order 的 JVM**，MyBatis-Plus 列元数据有缓存。
- **ShardingSphere 不能用 `STANDARD + MOD`** 配普通表（报 `can not use auto sharding algorithm`），
  必须 `COMPLEX` + 自定义算法。
- **服务间内部直连不要带 `/api` 前缀**（网关才剥前缀）。

## 9. 代码与文档约定

- 配置一律 `${ENV_KEY:默认值}` 外部化，不在代码里写死地址与密钥。
- 包结构固定 `controller / service / mapper / entity / dto / vo / config / mq`，秒杀在 `order/flash/`，分片算法在 `order/sharding/`。
- SQL 迁移在 `mall/sql/`，按序号命名。

### 文档怎么读（多 agent 共用仓库，务必遵守）

根目录只放本文件。全部主题文档已收进 `docs/`，**唯一入口是 `docs/INDEX.md`**。

1. 先读本文件 §8 红线、§5 命令，再看 `docs/INDEX.md` 的「按任务找文档」。
2. 只打开命中的那一篇。**禁止 `Glob **/*.md` 全量读**——`docs/` 有 96 个文件约 1.1 MB，
   全读既吃光上下文，又会把 10 月的旧方案当成现状。
3. 判断「现在做到哪一步」看 `docs/实施记录/` 里 12 月的那几篇，不要信 `docs/归档/`
   和 `docs/INDEX.md` §3 标了 `[stale]` 的文档。
4. `docs/归档/` 默认不读，只在追溯历史决策时进。
5. 想按旧路径找文件（原文件都平铺在根目录），查 `docs/归档/MOVED.tsv`。

### 新增文档放哪里

- 新文档一律进 `docs/` 对应的子目录，**不要再往根目录扔 md**。
- 命名 `主题_日期.md`；四类：方案 / 实施记录 / 排查报告 / 验收报告。
- 旧版被新版取代时，把旧版移入 `docs/归档/` 并在 `docs/INDEX.md` §4 登记，
  不要两份并存在原目录——这是上一轮文档堆积到 87 篇的主因。

### 别碰别的 agent 的私有记忆

- `.workbuddy/memory/`（`MEMORY.md` 为索引，按日归档）、`.cursor/`、`.claude/`、`.qoder/`
  是各 AI 工具的私有记忆，已 gitignore。**不属于共享契约：不要清理、不要提交，也不要当事实来源。**
- 共享的协作约定放 `.agent/`（`memory/` 存结论、`handoff/` 存交接单），规则见 `.agent/README.md`。
- `.archive/` 是文档回滚备份（含 SHA256 清单），已 gitignore，只读不改。
- `*.log`、`target/`、`node_modules/`、`.history/`、`*.bak` 同样忽略，不要提交。

## 10. 交互红线

- **涉及本地计算机的操作，默认先给方案，等用户明确确认后再实施。** 确认前只做必要的只读检查，说明拟执行的操作及影响范围，不改动本地文件、配置、数据或系统状态。超出已确认范围的改动须另行确认。
- **跑服务、Maven 打包、起中间件、前端 `dev`/`build` 之前必须先问用户确认**；纯读操作（读文件、查进程、查端口）可以直接做。
- **判断项目进度必须看实际代码与文件**，不能只信旧文档或旧记忆里的结论。
