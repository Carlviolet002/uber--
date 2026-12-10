# 下单链路 HikariCP 连接池死锁诊断与修复

> 发现日期：2026-12-09　|　触发场景：100 并发 / 60s 压测（`run-bench.cmd 100 10 60`）
> 相关压测报告：`mall/scripts/bench-reports/r20261209_102408`（严格）、`r20261209_103024`（宽松）
> 修复方案：B（AFTER_COMMIT 事件监听）+ C（幂等 key 加时间戳），已实施并编译通过。

---

## 一、现象

两轮压测的下单接口表现一致地糟糕，且**开跑即卡死**：

| 指标 | 严格模式 102408 | 宽松模式 103024 |
|---|---|---|
| POST 创建订单样本 | 753 | 895 |
| 失败率 | 79.68% | 67.04% |
| 平均响应 | 7984ms | 6719ms |
| P90 | 10002ms | 10015ms |
| 标准偏差 | 3130ms（双峰） | — |

失败样本时间分布：成功样本只出现在开跑后 1~2 秒（10:25:10-11 / 10:31:26-27），
随后 600 个请求**全部卡满 10 秒**超时。

JMeter jtl 里的失败原因：`SocketTimeoutException: Read timed out`（JMeter 的 `response_timeout=10000`）。
但这只是客户端视角——服务端实际卡了更久。

---

## 二、根因证据链（order.log）

`~/mall/logs/order.log`（65MB / 43 万行）压测时段的关键片段：

```
10:25:11.619  正常下单日志突然中断
      ⬇ 整整 30 秒空白
10:25:41.609  WARN  CannotCreateTransactionException: Could not open JDBC Connection for transaction
10:25:41.615  WARN  outbox 事件登记失败（不影响订单成立）... err=CannotCreateTransactionException
10:25:41.616  ERROR [global-exception]
10:25:41.6xx  Caused by: java.sql.SQLTransientConnectionException:
              HikariPool-1 - Connection is not available, request timed out after 30000ms.
                at HikariPool.createTimeoutException(HikariPool.java:696)
                at DataSourceTransactionManager.doBegin(DataSourceTransactionManager.java:269)
                at OrderService.persistOrder(...)   ← 开事务时拿不到连接
```

服务端卡了 **30 秒**（Hikari 默认 connection-timeout），JMeter 的 10 秒先超时，所以 jtl 里看到的是 `Read timed out`。

---

## 三、根因：REQUIRES_NEW 嵌套导致连接池自锁（死锁）

### 3.1 原代码结构

`OrderService.persistOrder` 是一个 `@Transactional` 主事务方法，持有 1 个 JDBC 连接。
在它内部，又通过 `self`（自注入代理）调用了两个 `REQUIRES_NEW` 方法：

| 方法 | 事务传播 | 连接需求 |
|---|---|---|
| `persistOrder`（主事务） | `@Transactional` | 持有第 1 个连接 |
| `self.writeStatusLogNewTx(...)` | `REQUIRES_NEW` | 挂起主事务，新开事务→借第 2 个连接 |
| `self.enqueueOutboxNewTx(...)` | `REQUIRES_NEW` | 再借第 3 个连接 |

### 3.2 死锁过程

HikariCP 默认 `maximumPoolSize=10`（yml 未配置，走 Spring Boot 默认值）。100 并发下：

```
10 个请求进入 persistOrder，各占 1 个连接 → 连接池耗尽（10/10）
每个主事务内部又要 REQUIRES_NEW 借第 2 个连接 → 借不到 → 等待
→ 没有任何连接被释放（都在等内层连接）→ 全员互锁
→ 30 秒后 Hikari 超时抛 SQLTransientConnectionException
```

`[scheduling-1]` 的 Outbox 定时投递任务也在并发抢连接，进一步加剧竞争。

### 3.3 一句话总结

> 主事务持有连接不放，却在事务内部嵌套开启新事务去借第二个连接；池子占满后所有事务互相等待，形成连接池自锁死锁。并发越高、死锁越彻底——这正是"开跑即卡死"的原因。

---

## 四、修复方案

### 4.1 方案 B：辅助动作移到 AFTER_COMMIT（治本）

**原理**：把 `writeStatusLogNewTx` 和 `enqueueOutboxNewTx` 从主事务内部，改到**主事务提交之后**执行。
此时主事务的连接已归还连接池，新开事务不再与主事务竞争连接，死锁消除。

**实现**：用 Spring 的 `@TransactionalEventListener(phase = AFTER_COMMIT)`。

改造前：
```java
// persistOrder 主事务内
self.writeStatusLogNewTx(...);          // REQUIRES_NEW，嵌套借连接 → 死锁
registerOrderEvents(...);               // 内部 self.enqueueOutboxNewTx → 死锁
```

改造后：
```java
// persistOrder 主事务内只发布事件
applicationEventPublisher.publishEvent(
    OrderCreatedEvent.of(order, null, PENDING_PAY, "USER", pickup, orderTask, ...));
```

```java
// 新监听器：主事务提交后执行
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void onOrderCreated(OrderCreatedEvent event) {
    orderService.writeStatusLogNewTx(...);       // 此时连接已归还
    orderService.enqueueOutboxNewTx(...);        // 不再嵌套
}
```

**语义保持**：
- 状态日志 / outbox 仍是独立事务（REQUIRES_NEW），失败仅 warn 不影响已提交的订单。
- 自提单仍不登记 `order.created`（源头隔离，不进派单池）。
- D6-B 延迟关单事件仍按 `mqTimeoutEnabled` 开关登记。

**为什么不用 @Async**：状态日志和 outbox 都是本地 DB insert，耗时极短；异步化会引入线程池与事务上下文复杂度，收益有限。AFTER_COMMIT 同步执行已足够消除死锁。

### 4.2 方案 C：幂等 key 加时间戳（数据洁净）

原 jmx 下单幂等 key：`bench_order_${__threadNum}_${__counter(,)}`，每轮都从 1 开始，
与历史压测 key 重复，导致开跑瞬间大量"幂等命中"（没真落库）：

```
10:25:10 [persistOrder] 幂等命中（uniq_token 重复）idempotentKey=bench_order_1_1
```

改为加时间戳前缀：`bench_${__time(yyyyMMddHHmmss)}_${__threadNum}_${__counter(,)}`，
每轮 key 全局唯一，压测数据干净。

---

## 五、改动清单

### 代码（mall-order）

| 文件 | 改动 |
|---|---|
| `event/OrderCreatedEvent.java` | 新增：订单创建事件，承载辅助动作所需数据 |
| `event/OrderCreatedAfterCommitListener.java` | 新增：AFTER_COMMIT 监听器，执行状态日志 + outbox 登记 |
| `service/OrderService.java` | 注入 `ApplicationEventPublisher`；`persistOrder` 尾部改为发布事件；新增 `buildOrderTask`（纯内存构建）；删除死代码 `registerOrderEvents` |
| `test/.../OrderServiceIdempotencyTest.java` | 适配新构造器；用 mock `ApplicationEventPublisher` + 同步触发监听器，保持原断言有效 |

### 脚本

| 文件 | 改动 |
|---|---|
| `mall/scripts/bench.jmx` | 下单幂等 key 加时间戳前缀；注释补充限流说明 |

---

## 六、验证结果

```bash
mvn -o test -pl mall-order -am
```

- **BUILD SUCCESS**，order 模块 32 个单测全绿：
  - FlashRateLimiterTest 5/5
  - **OrderServiceIdempotencyTest 4/4**（改造涉及）
  - OrderStateMachineTest 6/6
  - OutboxServiceTest 9/9
  - OrderGeneShardingAlgorithmTest 8/8
- 单测中的 `[persistOrder] 幂等命中` / `订单号冲突重试` / `[outbox] 投递失败` 等 WARN/ERROR 是测试用例刻意触发的分支，非失败。

> 红线遵守：仅编译 + 单测，**未打包、未重启服务、未跑压测**。生产验证需重新打包 order 并重启后，由用户自行重压。

---

## 七、待办与后续

1. **重新打包 + 重启 order** 使修复生效（需用户确认；jar 是 `mall-order-0.0.1-SNAPSHOT.jar`，重打包前先停对应 java 进程，避免文件锁）。
2. **重压下单**：确认 10s 卡死消失、P99 回到正常水位。
3. **秒杀另一个独立问题**：用户级令牌桶 `rateLimitUser=5/s` 会挡掉单用户并发（100 并发下 99% 请求返回 `code=429 抢购人数过多`）。要测真实秒杀吞吐需：
   - 调大 `mall.flash.rate-limit-user` / `rate-limit-global` 配置，或
   - 改用多用户 token 池（每用户独立 5/s）。
   - **配置已外部化**（本次改动）：`application.yml` / `application-real.yml` 增加
     `mall.flash.rate-limit-user: ${MALL_FLASH_RATE_LIMIT_USER:5}` 与
     `rate-limit-global: ${MALL_FLASH_RATE_LIMIT_GLOBAL:200}`。实测验证（ApplicationContextRunner）：
     启动参数 `--mall.flash.rate-limit-user=500` ✅生效、`-Dmall.flash.rate-limit-user=600` ✅生效。
     注意全大写下划线系统属性 `System.setProperty("MALL_FLASH_RATELIMITUSER")` ❌不生效
     （那是环境变量专用，映射规则不同）。改 yml 需重新打包才生效。
4. **接口文档补充**：网关无独立限流 filter，但秒杀业务层 `FlashRateLimiter` 有令牌桶（用户 5/s、全局 200/s）。

---

## 七-补、2026-12-09 12:42 重新打包部署后的验证结果（重要：B 方案不够）

重新打包部署（新 jar 已含 AFTER_COMMIT 类 + flash 外部化配置）后重压 `r20261209_123809`，
发现**下单 10s 卡死依旧**（88.24% 失败、600 个超时、Hikari 30s 超时重现），
秒杀仍 100% 429（因启动参数没带 `--mall.flash.rate-limit-user`，默认仍是 5/s）。

### 下单为何仍卡（B 方案 incomplete）

order.log 证据：
```
[AFTER_COMMIT] 状态日志写入失败 ... CannotCreateTransactionException
[global-exception] CannotCreateTransactionException: Could not open JDBC Connection
    at OrderService.create(OrderService.java:297) → self.persistOrder()  ← 主事务都借不到连接
HikariPool-1 - Connection is not available, request timed out after 30000ms
```

**根因**：监听器用的是 `@TransactionalEventListener` **同步执行**（改造时刻意没加 @Async）。
虽然辅助动作从"事务内嵌套"移到"事务后"，但仍是**同一批请求线程**：
- 请求 A 主事务提交 → 连接归还
- 同一线程立刻同步执行监听器 → 再借连接做辅助写
- 100 请求的线程在监听器里又各占连接 → 与后来请求的主事务**继续抢这 10 个连接**

即"事务内嵌套"变成"事务后串行"，**连接需求总量没变**，池子照样耗尽。

### 下一步治本方案（二选一，需改代码+重新打包）

1. **监听器异步化**：`@Async` + 独立线程池，让辅助写脱离请求线程；请求线程提交后立刻返回，
   连接马上归还，不再参与竞争。注意：异步监听器里的 REQUIRES_NEW 要确保事务上下文正确。
2. **连接池扩容兜底**：yml 加 `spring.datasource.hikari.maximum-pool-size: 50` +
   `connection-timeout: 5000`，让池子装得下"主事务 + 监听器"的双倍连接需求。
   治标但配合异步化最稳。

**最优**：1 + 2 一起做（异步化减少连接需求 + 扩容兜底突发并发）。

---

## 八、关键教训

- 高并发下，**事务内嵌套 REQUIRES_NEW 借连接**是连接池死锁的经典诱因；辅助动作（日志、事件登记）应在主事务提交后执行。
- 客户端 `Read timed out` 不一定是下游慢，可能是服务端连接池耗尽——必须看服务端日志的 `HikariPool - Connection is not available` 才能定性。
- 压测数据"开跑即卡死" + 标准偏差极大（双峰），优先怀疑连接池/线程池耗尽，而非代码逻辑慢。
