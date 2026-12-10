# mall 外卖平台 — 架构设计文档

> 项目：`F:\WinData\毕设qoder\mall` ｜ groupId `com.carl` / version `0.0.1-SNAPSHOT` ｜ 类美团外卖平台 · 微服务 + 派单调度算法（毕业设计）
> 本文所有结论均基于源码与 `pom.xml` 实际核实（`mall-h5/` 为独立前端，不在 Maven modules 内；`mall-sim` 为离线仿真器）。

---

## 一、架构总览

### 1.1 一句话概括
Spring Boot 3.2.5 + Spring Cloud 2023.0.2 微服务架构，**6 个业务服务 + 1 个网关 + 1 个公共库 + 1 个仿真器**，以**派单调度算法**为研究主体，通过 **mock / real 双模**实现"零中间件可演示、全中间件可上生产"。

### 1.2 逻辑架构图

```
                         ┌──────────────┐
                         │   mall-h5    │  Vue3 + Vant + Vite + Pinia（移动端 750px）
                         │  (前端 SPA)   │
                         └──────┬───────┘
                                │ HTTP /api/** · WS /ws/**
                         ┌──────▼───────┐
                         │ mall-gateway │  :8080 WebFlux 网关
                         │  JWT鉴权/路由  │  白名单放行 + 注入 X-User-* 头
                         └──────┬───────┘
        ┌──────────┬────────────┼────────────┬──────────┬──────────┐
        │          │            │            │          │          │
   ┌────▼───┐ ┌────▼───┐ ┌──────▼───┐ ┌──────▼───┐ ┌────▼───┐ ┌────▼───┐
   │ user   │ │ shop   │ │  order   │ │ dispatch │ │  chat  │ │ (flash)│
   │ :8081  │ │ :8082  │ │  :8083   │ │  :8084   │ │ :8085  │ │ order内│
   └────┬───┘ └────┬───┘ └──────┬───┘ └────┬─────┘ └────┬───┘ └────────┘
        │          │            │           │            │
        └──────────┴───── mall-common ──────┴────────────┘
              （统一响应/异常/JWT/韧性/服务发现/缓存·事件·GEO 抽象/雪花ID）
                                │
              ┌─────────────────┼─────────────────┐
              │                 │                 │
         Nacos注册中心     RabbitMQ事件总线      Redis缓存/GEO/秒杀
         (服务发现)      (topic + 延迟消息)    (幂等/Cache-Aside)
              │
         MySQL mall_db（real 统一库）/ H2 内存库（mock）
```

### 1.3 模块清单（证据：`mall/pom.xml` 的 `<modules>`，共 8 个 Java 模块）

| 模块 | artifactId | 端口 | 职责 |
|---|---|---|---|
| mall-common | `mall-common` | 无（纯库） | 统一返回体、异常处理、JWT、缓存/事件/GEO 抽象（mock+real）、韧性模板、服务发现、雪花 ID |
| mall-gateway | `mall-gateway` | 8080 | API 网关（WebFlux）：路由、JWT 鉴权、跨域 |
| mall-user | `mall-user` | 8081 | 用户服务：注册登录、个人信息、收货地址、站内消息 |
| mall-shop | `mall-shop` | 8082 | 商家服务：商家/分类/菜品管理 + 订单操作代理 |
| mall-order | `mall-order` | 8083 | 订单服务：下单、支付、状态机、骑手/商家协同、WS 推送、秒杀（神抢手） |
| mall-dispatch | `mall-dispatch` | 8084 | 派单服务（毕设研究主体）：最近/GEO/匈牙利三种策略 + 批次调度 |
| mall-chat | `mall-chat` | 8085 | 聊天服务：用户↔商家/骑手实时 IM（STOMP over WS，一单一群） |
| mall-sim | `mall-sim` | 无（非 Web） | 派单策略离线仿真器，复用 dispatch 三种策略对比 A/B/C |

> 启动类统一用 `@SpringBootApplication(scanBasePackages = "com.carl.mall")` 扫描全包，使 common 中按 `mall.mock.enabled` 条件装配的实现生效。order/dispatch 额外有 `@EnableScheduling` + `@EnableRabbit`；chat 有 `@EnableDiscoveryClient`。

---

## 二、技术栈（证据：`mall/pom.xml` properties + dependencyManagement）

| 技术 | 版本 | 说明 |
|---|---|---|
| Java | **21** | `java.version`=21、`maven.compiler.release`=21，compiler 插件 3.13.0 |
| Spring Boot | **3.2.5** | — |
| Spring Cloud | **2023.0.2** | — |
| Spring Cloud Alibaba | **2023.0.1.2** | Nacos discovery/config |
| MyBatis-Plus | **3.5.5** | `mybatis-plus-spring-boot3-starter`，无 mapper XML |
| JJWT | **0.12.5** | api / impl / jackson 三个依赖，新 API `parser().verifyWith()` |
| Resilience4j | **2.1.0** | common/dispatch 由 Spring Cloud BOM(3.1.1) 管理；order/chat 显式 2.1.0，最终一致 |
| MySQL | 8（Boot BOM 管理） | `com.mysql:mysql-connector-j` |
| H2 | Boot BOM 管理 | mock 内存库，`MODE=MySQL` |
| Redis / RabbitMQ | Boot BOM 管理 | `starter-data-redis` / `starter-amqp`（amqp-client 5.19.0） |
| Nacos | Alibaba BOM 管理 | discovery + config starter |
| Actuator + Prometheus | Boot BOM 管理 | 经 common 传递，暴露 health/info/prometheus/metrics |

> 注意：`mall-dispatch` 的 repackage 用 `<classifier>exec</classifier>`，因为 `mall-sim` 依赖它，需保留普通 jar 供依赖。

---

## 三、配置体系：profile + mock/real 双模

### 3.1 机制
- **profile**：各服务 `application.yml` 设 `spring.profiles.active: mock`；`--spring.profiles.active=real` 激活 `application-real.yml`。
- **mock 开关**：`mall.mock.enabled` —— mock 文件为 `true`，real 文件为 `false`。
- **条件装配**：`@ConditionalOnProperty` 成对切换接口实现。

| 抽象接口 | mock 实现 | real 实现 |
|---|---|---|
| `CacheService` | `MockCacheService`（ConcurrentHashMap + TTL，matchIfMissing=true） | `RedisCacheService`（`@ConditionalOnClass(StringRedisTemplate)`） |
| `GeoIndex` | `MockGeoIndex`（内存 + Haversine） | `RedisGeoIndex`（GEOADD / GEORADIUS，锁定 Redis 5.0.7） |
| `EventPublisher` | `MockEventPublisher`（打日志） | `RabbitEventPublisher`（发 MQ） |
| 秒杀 `FlashInventory` | `MockFlashInventory` | `RedisFlashInventory` |
| 秒杀 `FlashPushService` | `DirectFlashPushService` | `RedisFlashPushService`（pub/sub 跨实例） |
| MQ 声明类 | 不装配 | `@ConditionalOnProperty(mall.mock.enabled=false)` |

- **JWT secret 双模同值**：`${MALL_JWT_SECRET:mall-dispatch-bishe-jwt-secret-key-2026-carl-ok-1234567890}`，保证 token 互通。
- **外部化配置**：端口 `${SERVER_PORT:808X}`、DB `${MALL_MYSQL_URL...}`、Redis `${MALL_REDIS_HOST/PASS}`、Rabbit `${MALL_RABBIT_*}`、Nacos `${MALL_NACOS_ADDR}`、业务 `${MALL_DISPATCH_STRATEGY:B}`、`${MALL_ORDER_PAY_TIMEOUT_MINUTES:15}` 等。

### 3.2 两种运行模式对比

| 维度 | mock 模式 | real 模式 |
|---|---|---|
| 数据库 | 每模块独立 H2 内存库 `mall_user/shop/order/dispatch/chat` | 统一 MySQL 库 `mall_db` |
| 中间件 | 零依赖，开箱即跑 | MySQL + Redis + RabbitMQ + Nacos |
| 服务发现 | 关闭，网关直连 `localhost:808X` | 开启，网关 `lb://mall-xxx` |
| 缓存/事件/GEO | 内存实现 | Redis / RabbitMQ 实现 |
| 消息/延迟关单 | 不投递 | Outbox + x-delayed-message |
| 适用 | 演示 / 答辩 / 本地开发 | 生产级验证 |

---

## 四、服务治理

### 4.1 Nacos 服务注册发现
- 开关：mock `discovery.enabled: false`；real `true` + `server-addr: ${MALL_NACOS_ADDR:localhost:8848}` + namespace。
- 网关 real 路由 `lb://mall-user` 等，需显式引 `spring-cloud-starter-loadbalancer`。
- **核心类 `ServiceEndpointResolver`**（`mall-common/.../discovery/`）：
  - 开关 `mall.services.use-nacos`（默认 true）；
  - `ObjectProvider<LoadBalancerClient>` + `lb.choose(serviceName)` 解析出 `http://ip:port`；
  - 回退场景（关闭开关 / 无 LB Bean / 无实例 / 异常）一律返回调用方传入的 fallback 直连地址 `mall.services.*-url`；
  - 每次调用实时解析，实例上下线即时生效。
- Nacos Config **默认关闭**：仅当 `spring.config.import` 非空才生效（设 `MALL_NACOS_CONFIG_IMPORT=optional:nacos:mall-user.yml`），`refresh-enabled: true`。

### 4.2 Resilience4j 韧性封装
**核心类 `ResilienceTemplate`**（`mall-common/.../resilience/`）：
- 熔断 + 退避重试：`CircuitBreaker.decorateSupplier(cb, Retry.decorateSupplier(retry, supplier))` + 手动 catch（Resilience4j 2.x 移除 `Decorators`）。
- 参数：熔断 `failureRateThreshold=50`、open 等待 10s、COUNT_BASED 滑窗 10；重试 `maxAttempts=3`、wait 500ms。
- 异常识别：**仅 `RestClientException` 计入熔断/触发重试**；`BizException` 透传不重试。
- 按 name 隔离：`ConcurrentHashMap<String, CircuitBreaker/Retry>`，name 建议 `服务.接口`（如 `dispatchOrder.pending`）。
- 降级：失败执行 fallback。
- 超时不在此模板，而在各 RestClient 的 `SimpleClientHttpRequestFactory`：connect 1000ms / read 2000ms。

---

## 五、网关设计（mall-gateway，:8080）

### 5.1 路由表（证据：gateway `application.yml` / `application-real.yml`）

| 路由 id | 路径前缀 | mock 目标 | real 目标 | StripPrefix |
|---|---|---|---|---|
| mall-user-route | `/api/user/**` | http://localhost:8081 | lb://mall-user | 1 |
| mall-shop-route | `/api/shop/**` | :8082 | lb://mall-shop | 1 |
| mall-order-route | `/api/order/**` | :8083 | lb://mall-order | 1 |
| mall-flash-route | `/api/flash/**` | :8083 | lb://mall-order（与 order 同服务） | 1 |
| mall-dispatch-route | `/api/dispatch/**` | :8084 | lb://mall-dispatch | 1 |
| mall-chat-route | `/api/chat/**` | :8085 | lb://mall-chat | 1 |
| mall-chat-ws-route | `/ws/chat**` | :8085 | lb://mall-chat | 无 |
| mall-order-ws-route | `/ws/**` | :8083 | lb://mall-order | 无 |

> 所有 REST 路由 StripPrefix=1 剥掉 `/api`，故 Controller 上的 `@RequestMapping` 均无 `/api` 前缀。WS 路由中 chat 在前，保证 `/ws/chat` 不被通用 `/ws/**` 抢走。

### 5.2 过滤器
- **跨域** `CorsConfig`：`CorsWebFilter`，`addAllowedOriginPattern("*")` + `allowCredentials(true)` + maxAge 3600s。
- **鉴权** `JwtAuthFilter`（GlobalFilter，order=-100）：白名单（`/api/user/login`、`/api/user/register`、`/api/dispatch/rider/login`、`/actuator/**`）与 `/ws/` 前缀直接放行；其余校验 `Authorization: Bearer`，解析后注入 `X-User-Id` / `X-User-Role` / `X-User-Roles` 三个头；失败返回 401 JSON。

### 5.3 限流现状（如实说明）
网关层**未实现** `RequestRateLimiter`；`FlashProperties` 虽声明 `rateLimitUser=5` / `rateLimitGlobal=200` 令牌桶字段，但全库无使用点 —— **令牌桶限流尚未落地**，当前秒杀靠 Lua 原子扣减 + 幂等 + 限购保证正确性。

---

## 六、公共模块 mall-common（共享组件）

| 分类 | 类 | 要点 |
|---|---|---|
| 统一响应 | `result/Result.java`、`ResultCode.java` | `{code,msg,data}`；code 200/400/401/403/404/500 |
| 异常处理 | `exception/GlobalExceptionHandler.java`、`BizException.java` | `@RestControllerAdvice`，不继承 ResponseEntityExceptionHandler（兼容 WebFlux） |
| JWT | `jwt/JwtUtil.java`、`JwtProperties.java` | jjwt 0.12 新 API；双写 roles 位掩码与 legacy role |
| 韧性 | `resilience/ResilienceTemplate.java` | 熔断 + 退避重试 + 降级（见 4.2） |
| 常量 | `constant/CommonConstant.java`、`OrderStatus.java`、`RoleBitmask.java` | 头名、GEO key `geo:rider:online`、订单状态 1~11、角色位掩码 |
| 配置 | `config/RabbitJsonConfig.java` | 唯一 `Jackson2JsonMessageConverter` Bean，修复 MQ 载荷序列化 |
| 服务发现 | `discovery/ServiceEndpointResolver.java` | Nacos 解析 + 失败回退（见 4.1） |
| 抽象 | `cache/`、`event/`、`geo/` | 三套 Mock/Real 实现（见 3.1） |
| ID | `id/SnowflakeIdGenerator.java` | 自定义 epoch 2024-01-01，worker 10bit/seq 12bit，线程安全 |
| DTO | `dto/OrderTask/RiderState/AssignResult/CandidateDetail/LoginResult` | 跨服务传输对象 |
| 工具 | `util/DistanceUtil.java` | Haversine 球面距离 |

---

## 七、服务间调用

**关键：项目未使用 Feign / RestTemplate / WebClient**，统一采用 **Spring 6 `RestClient`（同步）+ `ServiceEndpointResolver`（服务发现）+ `ResilienceTemplate`（韧性）**，直连内部 `/internal/...` 接口，不经网关。

| 调用方 → 被调方 | 客户端类 | 用途 |
|---|---|---|
| dispatch → order | `dispatch/client/OrderClient.java` | 待派列表、派单、骑手接单/取餐/送达、状态、骑手订单 |
| dispatch → user | `dispatch/client/UserClient.java` | 骑手登录校验 |
| order → user | `OrderService` 内联 | 地址查询 |
| order → shop | `OrderService` 内联 | 商家详情、菜品 |
| order → chat | `order/client/ChatClient.java` | 骑手接单后自动入群（失败仅告警） |
| shop → order | `shop/service/ShopOrderProxyService.java` | 接单/拒单/出餐/订单列表/评价代理 |
| chat → order | `chat/client/OrderClient.java` | 订单参与者校验（聊天权限） |
| chat → shop | `chat/client/ShopClient.java` | 商家信息查询 |

模式：`SimpleClientHttpRequestFactory`（connect 1000/read 2000）→ `resolver.resolve(服务名, fallback)` → `RestClient.builder().baseUrl(...)` → `.retrieve().body(new ParameterizedTypeReference<Result<T>>(){})`。

---

## 八、消息驱动（RabbitMQ）

### 8.1 交换机 / 队列 / 路由键总表

| 交换机(type) | 路由键 | 队列 | 生产者 | 消费者 |
|---|---|---|---|---|
| `x.order`(topic) | `order.created` | `q.dispatch.assign` | order（Outbox） | dispatch `DispatchMqConsumer` |
| `x.order`(topic) | `order.paid` | `q.shop.accept` | order | shop `ShopPaidOrderConsumer` |
| `x.order`(topic) | `order.#` | `q.user.message` | order | user `MessageConsumer`（站内消息） |
| `x.rider`(topic) | `rider.assigned` | `q.order.rider` | dispatch | order `RiderAssignedConsumer`（WS 推送） |
| `x.order.delay`(x-delayed-message) | `order.timeout` | `q.order.timeout` | order（Outbox 延迟） | order `TimeoutCloseConsumer` |
| `x.flash`(topic,durable) | `flash.grab.success` | `q.flash.grab` | order 秒杀 | order `FlashOrderConsumer` |

### 8.2 延迟消息
`MqTimeoutConfig` 声明 `CustomExchange("x.order.delay","x-delayed-message",true,false,{x-delayed-type:topic})`；`publishDelayed()` 通过 `setDelayLong(delayMinutes*60000)` 设置 `x-delay` 头。开关 `@ConditionalOnExpression("mock=false and mq-timeout=true")`，关闭回退 `PayTimeoutScanner` 30s 扫描。

### 8.3 Outbox 模式（OP-3）
- `entity/OutboxEvent`（eventType/payload/delayMinutes/status 0待投递1已投递2死信/retryCount）。
- `enqueue()` 在**同一事务**落 `t_outbox`（写 `order.created` / `order.timeout`）。
- `publishPending()` `@Scheduled(fixedDelay=1000)` 扫描 status=0，按 delay 走 `publishDelayed`/`publish`，成功置 1，超 `MAX_RETRY=10` 置死信。
- 语义"**至少一次**"，消费端靠幂等兜底。
- 各 MqConfig 在多服务重复声明同一交换机/队列（幂等，无副作用），保证消费方先启动时队列已存在。

---

## 九、缓存设计

- 抽象 `CacheService`（set/get/delete with ttlSeconds），Mock=内存、Real=Redis。
- **Cache-Aside**（`OrderService` 读路径）：

| 数据 | key | TTL |
|---|---|---|
| 地址 | `o:addr:{id}` | 600s |
| 商家 | `o:shop:{id}` | 300s |
| 菜品 | `o:dishes:{shopId}:{dishIds}` | 120s |
| 幂等 | `idempotent:{key}` | 3600s |
| 商家待接单 Set | `shop:paid:{shopId}` | 24h（SADD 天然幂等） |
| 派单 GEO | `geo:rider:online` | — |

- 模式：先读缓存 → 未命中走 `fetchWithResilience` 远程调用 → **仅缓存成功非空结果**（避免污染降级空值）→ 写缓存失败仅告警。
- 失效：shop 服务改营业状态/菜品时 `cacheService.delete(...)`。
- 秒杀 key：`flash:stock:{itemId}`、`flash:bought:{itemId}:{userId}`、`flash:open:{itemId}`、`flash:grab:{userId}:{key}`（TTL 10min）、pub/sub `flash:pub:result:*` / `flash:pub:stock:*`。

---

## 十、安全体系

### 10.1 JWT 流程
登录（`/user/login` 白名单）→ `BCryptPasswordEncoder` 校验 → `JwtUtil.create(userId, roles位掩码, legacyRole, secret, ttl)` 签发（subject=userId，exp=now+ttl，TTL 4320 分钟约 72h）→ 前端 Bearer → 网关 `JwtAuthFilter` 校验并注入头 → 服务端 `@RequestHeader` 取身份。

### 10.2 多端身份位掩码（`RoleBitmask`）
`USER=1 / SHOP=2 / RIDER=4 / ADMIN=8`；`has(mask,target)` 按位与；`primary()` 优先级 ADMIN>RIDER>SHOP>USER。JWT 双写 `roles` + `role`，网关双写 `X-User-Roles` + `X-User-Role` 过渡兼容。注册时**拒绝 ADMIN**。

### 10.3 身份传递
网关→服务：`X-User-Id` / `X-User-Role` / `X-User-Roles`（常量 `CommonConstant.HEADER_*`）。`/internal/**` 内部调用不传用户头，靠内部接口约定。

---

## 十一、架构亮点

### 11.1 派单策略（`dispatch/strategy/`，毕设研究主体）
接口 `DispatchStrategy`，三实现：

| 策略 | 类 | 算法 |
|---|---|---|
| A | `NearestStrategy` | 全量骑手遍历最近贪心 |
| B | `GeoNearestStrategy` | GEO 圈选商家 3km 内 ≤20 骑手 + **多因子归一化评分**：`distScore=1/(1+km)`、`loadScore=1-load/capacity`、`fairScore=1/(1+acceptCount)`，权重热加载自 `t_dispatch_config` |
| C | `HungarianBatchStrategy` | 批次二分图最小权匹配，代价 `w1·取餐距离+w2·配送距离+w3·负载+w4·slack+w5·公平性`，含虚拟骑手补列、整行 INF 跳过、max-matrix=20 截断 |

- `StrategyService`：策略 A/B/C 运行时切换（upsert `t_dispatch_config`，5s 内生效），mode=auto/manual。
- `BatchDispatcher`：`@Scheduled(每5s)` 批次调度，`ReentrantLock` 单实例锁（注释标注集群需升级 Redis SETNX），落 `t_dispatch_record`（候选明细 JSON）/ `t_batch_stat`，回调 order 并发布 `rider.assigned`。
- `mall-sim` 离线仿真器复用三策略做 A/B/C 指标对比，`SimCompareController` 读 CSV 返回对比结果。

### 11.2 秒杀 Redis + Lua（神抢手）
- Lua `flash_grab.lua`：KEYS stock/bought，ARGV num/perLimit/open，原子 `DECRBY`+`INCRBY`；返回剩余库存≥0 / -1 库存不足 / -2 超限购 / -3 未开启；回补脚本 `flash_refund.lua`。
- `FlashGrabService.grab()`：幂等去重（SETNX，TTL 10min）→ Lua 扣减 → 落去重流水（`DuplicateKeyException` 兜底）→ WS 推库存 → 异步落单（mock 同步 / real 发 MQ）。
- `FlashOrderProcessor`：落单成功乐观锁更新 `t_flash_stock`（version 冲突重算），失败回补 Redis。
- `FlashReconcileTask`：`@Scheduled(cron=0/30...)` 对账 Redis 与 DB 库存，修复僵尸抢单。

### 11.3 事件驱动 + 订单状态机
- 事件发布点集中在 `OrderService`：`order.created` / `order.timeout`（Outbox）、`order.paid`、`order.urged`、`order.status.changed`；dispatch 发 `rider.assigned`。
- 订单状态（1~11）：`1待支付/2待接单/3派单中/4待取餐/5配送中/6已完成/7已取消/8已退款/9备餐中/11已送达待确认`。合法流转由 `OrderStateMachine.assertCanTransit` 校验，非法抛 `BizException`；自提单走 `2→9→11→6` 不进派单池；每次流转写 `t_order_status_log`。

### 11.4 幂等设计
下单三级防护：① Redis 幂等缓存前置 ② DB `uniq_token` 唯一约束 + `DuplicateKeyException` 返回已有订单 ③ Outbox 至少一次 + 消费端状态机幂等。秒杀另用 `flash:grab:` SETNX + `t_flash_grab_log` 唯一键。

### 11.5 可观测性（OP-5）
Actuator + Prometheus，各服务暴露 `health/info/prometheus/metrics`（order/dispatch 关掉 rabbit/redis health）。

---

## 十二、WebSocket 设计

三套端点，网关 `/ws/**` 全放行、token 走**查询参数**自解析：

| 端点 | 服务 | 技术 | 鉴权 | 说明 |
|---|---|---|---|---|
| `/ws/chat` | mall-chat | **STOMP over WS** | `ChatHandshakeInterceptor` 解析 query token→userId + role/peerId；CONNECT 封装 `ChatPrincipal` | 应用前缀 `/app`，广播 `/topic/session/{id}`，错误 `/user/queue/errors` |
| `/ws/order` | mall-order | 原生 TextWebSocketHandler | `parseUserId` 解析 token | `USER_SESSIONS`(userId→会话集)，单向推 `{type:ORDER_STATUS,...}` |
| `/ws/flash` | mall-order | 原生 WS | `FlashWsHandler` 解析 token | 两张表 `USER_SESSIONS` + `ITEM_SUBS`；real 经 Redis pub/sub 跨实例桥接 |

`ChatPrincipal.identity()`：用户=userId，商家/骑手=peerId，实现多端聊天身份映射。

---

## 十三、声明与实现差异（写文档/答辩时注意）

1. **网关限流未实现**：无 RequestRateLimiter；令牌桶字段仅声明未使用。
2. **Feign 未使用**：服务调用全部是 RestClient。
3. **模拟支付**：`PaymentMock` 存在，支付为模拟流程，无真实支付渠道。
4. **批派单锁**：单实例 `ReentrantLock`，集群需升级 Redis 分布式锁（设计取舍）。
5. **Resilience4j 版本**：common/dispatch 靠 BOM 传递，order/chat 显式 2.1.0，最终一致。
