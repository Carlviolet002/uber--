# 项目 bug 解决状态盘点

> 更新时间：2026-12-09 15:21
> 范围：压测专项排查期间（12-09）发现并处理的全部 bug，主 bug 为下单链路 HikariCP 连接池死锁
> 详细诊断：`下单链路HikariCP连接池死锁诊断与修复.md`

---

## 一、总览

| 编号 | Bug | 严重度 | 状态 | 修复方式 |
|---|---|---|---|---|
| BUG-01 | 下单链路 HikariCP 连接池自锁死锁 | 🔴 致命 | **修复已部署，待重压验证** | AFTER_COMMIT + @Async + 池扩容（三轮迭代） |
| BUG-02 | 秒杀 100% 返回 429「抢购人数过多」 | 🟠 高 | **修复已部署** | 配置外部化 + 启动参数调大限流 |
| BUG-03 | Redis/RabbitMQ 未起 → mall-order 启动失败 | 🟠 高 | **环境恢复**（非代码 bug） | 手动起中间件后重启 order |
| BUG-04 | WSL 部署旧 jar，修复全没进 | 🟡 中 | **已解决**（流程教训） | 重新打包 + unzip 校验 jar 内容 |
| BUG-05 | 压测幂等 key 跨轮重复，数据污染 | 🟡 中 | **已修复** | jmx key 加时间戳前缀 |
| BUG-06 | JMeter setUp 登录偶发失败 → 290 万条 401 垃圾数据 | 🟡 中 | 未修（偶发环境问题） | 建议加「登录失败即终止」防御 |

---

## 二、BUG-01 详解：HikariCP 连接池自锁死锁（本次主 bug）

### 2.1 现象

- 压测 `run-bench.cmd 100 10 60`（100 并发 / 60s），下单接口**开跑 1~2 秒后瞬间卡死**。
- 严格模式失败率 79.68%、宽松模式 67.04%，600 个请求全部卡满 10 秒。
- JMeter 报 `SocketTimeoutException: Read timed out`（客户端视角，10s 超时先触发）。

### 2.2 出问题的位置：订单流转链路第①步

死锁发生在链路**最上游**——`mall-order` 的 `OrderService.persistOrder()`（创建订单），支付→接单→派单→出餐→配送→确认一步都没执行到，入口锁死导致整条订单写链路全废。

### 2.3 根因：REQUIRES_NEW 嵌套借连接 → 连接池自锁

```
persistOrder（@Transactional 主事务，持有连接 1）
   ├─ self.writeStatusLogNewTx(...)   REQUIRES_NEW → 还要借第 2 个连接
   └─ self.enqueueOutboxNewTx(...)    REQUIRES_NEW → 再借一个连接
```

- HikariCP `maximumPoolSize=10`（yml 原未配置，走 Spring Boot 默认）。
- 100 并发下：10 个主事务各占 1 连接（池 10/10 满）→ 每个又等第 2 个连接 → **没有任何连接被释放 → 全员互锁**。
- 30 秒后 Hikari 抛 `SQLTransientConnectionException: request timed out after 30000ms`（order.log 10:25:11.619 → 10:25:41.609 有 30 秒空白，铁证）。
- 加剧因素：`[scheduling-1]` Outbox 定时投递线程也在抢连接。

### 2.4 为什么必须经 self 代理调用 REQUIRES_NEW（机制背景）

- Spring `@Transactional` 靠 AOP 动态代理实现，事务边界管理全在代理层。
- 同类内 `this.xxx()` 直调会**绕过代理**，`REQUIRES_NEW` 注解失效，辅助写跑进主事务（事务语义全错）。
- 所以用 `@Autowired @Lazy private OrderService self` 自注入代理，让调用打回代理 → `REQUIRES_NEW` 真正生效 → 挂起主事务、借新连接。
- **矛盾点**：self 代理解决了「自调用事务失效」，但 `REQUIRES_NEW` 真生效后带来「持连接 1 借连接 2」的结构性死锁风险——机制题与架构题要分开答。

### 2.5 为什么要拆两个独立事务（设计背景）

1. **跨库硬约束（最硬）**：分库分表后订单可能落 ds1，而 `t_order_status_log` / `t_outbox` 单表只建在 ds0，跨数据源本地事务不存在，只能拆。
2. **故障隔离**：辅助写失败仅 warn，不回滚订单（辅助动作失败不影响主链路）。
3. **语义解耦**：审计日志留痕、事件登记独立提交，主事务持锁时间窗最小化。
4. **代价**：失去「订单提交 ⇔ 事件必登记」的同事务原子性（幽灵事件风险），需 AFTER_COMMIT 时序 + 对账补偿弥补。


若看不懂：
这个问题分两层答：主事务在保什么，两个新事务各是什么、为什么要拆出去。代码注释（OrderService.java 293~295 行）其实已经把官方理由写死了，我展开讲。

1. 主事务 persistOrder 在做什么
只干一件事：保证订单落库的原子性。

t_order（订单主表）+ t_order_detail（明细）
两张表必须同生共死——订单主表写成功但明细丢了，这单就是废数据；反过来也一样。同一个本地事务包住这两张表的写入，这就是主事务的全部职责。注释里还特意强调了事务边界的纪律：远程调用（查地址、查店铺经纬度等）全部在事务外完成，事务只包本地写，把持连接时间压到最短。

2. 两个新事务各是什么
方法	写什么	用途
writeStatusLogNewTx	t_order_status_log	状态流转审计日志：谁、什么时候、把订单从什么状态改到什么状态，答辩/排查/对账全靠它
enqueueOutboxNewTx	t_outbox	本地消息表：登记 order.created 等事件，后台 @Scheduled 扫描后投 RabbitMQ（通知商家、延迟关单等下游全靠它）
3. 为什么不直接写进主事务，非要另开
理由①（最硬的，本项目特有）：跨库了，想同事务也做不到。 分库分表之后，订单按 user_id 基因可能落 ds1，而 t_order_status_log 和 t_outbox 是单表兜底、只建在 ds0。MySQL 本地事务只能在同一个数据源内保证原子——订单在 ds1、outbox 在 ds0，物理上就不存在“同一个事务”这回事。所以不是“选择”另开事务，是分片架构下只能这样拆。

理由②：故障隔离——辅助动作失败不能拖垮主链路。 状态日志和 outbox 都是“锦上添花”的旁路写。日志表 INSERT 失败、outbox 序列化失败，如果和订单绑在一个事务里，订单就得跟着回滚——用户下单失败，原因却是“审计日志没写进去”，这说不通。所以设计成：辅助事务失败仅 warn，订单照常成立，靠对账/补偿兜底。

理由③：语义解耦。 日志要留痕、事件要登记，但它们的生灭不该和订单绑定。拆成独立小事务还有个附带好处：主事务持有的连接、行锁时间窗最小化。

4. 代价（面试时主动说出来是加分项）
拆出去不是免费的，两个代价都真实发生过：

连接池死锁——就是昨天那次事故。REQUIRES_NEW 要在主事务持有连接的同时再借一个，池子小、并发高就互锁。最终修复（AFTER_COMMIT + @Async + 池扩容）本质是调整了事务边界：先让主事务提交、连接归还，再做辅助写。
幽灵事件风险——传统 outbox 模式其实要求事件和业务写同一个事务，才能保证“订单提交 ⇔ 事件必登记”。本项目因为跨库做不到同事务，原实现里如果主事务在 outbox 登记之后回滚，就会出现“事件已提交、订单却不存在”的幽灵事件。改成 AFTER_COMMIT 后这个风险也顺带消除了：只有订单真正提交成功才发布事件。
一句话总结：主事务管订单原子性；两个独立事务是被“跨库 + 故障隔离”逼出来的拆分，代价是失去同事务原子性，所以要用 AFTER_COMMIT 时序 + 对账补偿来补。

### 2.6 修复迭代（三轮）

| 轮次 | 时间 | 方案 | 结果 |
|---|---|---|---|
| 第 1 轮 | 10:47 | 方案 B：`@TransactionalEventListener(AFTER_COMMIT)` 把状态日志/outbox 移出主事务 + 方案 C：幂等 key 加时间戳 | ❌ **不够**——监听器同步执行，仍是同一批请求线程，辅助写从「事务内嵌套」变「事务后串行」，连接需求总量没变，12:38 重压 88.24% 失败依旧 |
| 第 2 轮 | 12:48 | 监听器加 `@Async(OrderAsyncConfig.ORDER_EVENT_EXECUTOR)`（辅助写脱离请求线程）+ yml 加 `hikari.maximum-pool-size:${MALL_DB_POOL_SIZE:50}` / `connection-timeout:${MALL_DB_CONN_TIMEOUT:8000}`（扩容兜底） | ✅ 编译+单测通过 |
| 部署 | 12:53~12:54 | 重新打包、拷入 WSL `~/mall/` | ✅ jar 内容已 unzip 校验 |
| 重启 | 14:44 | order 带新 jar 重启（PID 2317），同时带 `--mall.flash.rate-limit-user=5000 --mall.flash.rate-limit-global=50000` | ✅ 服务运行中 |

### 2.7 当前状态与待办

- **状态**：代码修复已全链路部署，服务健康，**尚未重压验证**。
- **待办**：
  1. 重压 `run-bench.cmd 100 10 60`，确认下单 10s 卡死消失、P99 回正常水位，数据才能进论文。
  2. 单测基线：order 模块 32 用例全绿（FlashRateLimiter 5 / 幂等 4 / 状态机 6 / Outbox 9 / 分片 8）。

### 2.8 涉及文件清单

| 文件 | 改动 |
|---|---|
| `mall-order/.../event/OrderCreatedEvent.java` | 新增：订单创建事件 |
| `mall-order/.../event/OrderCreatedAfterCommitListener.java` | 新增：AFTER_COMMIT + @Async 监听器 |
| `mall-order/.../config/OrderAsyncConfig.java` | 新增：ORDER_EVENT_EXECUTOR 独立线程池 |
| `mall-order/.../service/OrderService.java` | persistOrder 尾部改 publishEvent；保留 REQUIRES_NEW 方法；删除 registerOrderEvents |
| `mall-order/src/main/resources/application.yml` / `application-real.yml` | hikari maximum-pool-size=50 / connection-timeout=8000（外部化） |
| `mall/scripts/bench.jmx` | 幂等 key 加时间戳前缀 |
| `OrderServiceIdempotencyTest.java` | 适配新构造器（mock publisher） |

### 2.9 关键教训

1. 事务内嵌套 `REQUIRES_NEW` 借连接是连接池死锁的经典诱因；辅助动作应在主事务提交后执行。
2. 客户端 `Read timed out` 不一定下游慢——必须看服务端日志 `HikariPool - Connection is not available` 才能定性。
3. 「开跑即卡死 + 标准偏差双峰」优先怀疑连接池/线程池耗尽，而非代码逻辑慢。
4. AFTER_COMMIT **同步**监听器不减少连接需求，必须配合 @Async 才真正脱离请求线程。
5. 修复部署必须验证 jar 内容（unzip -l），否则可能压测半天测的是旧代码。

---

## 三、其余 bug 简记

### BUG-02 秒杀 100% 返回 429
- **根因**：order 业务层 `FlashRateLimiter` 令牌桶（不在网关），用户级默认 5/s、全局 200/s，单用户 100 并发被挡 99%。
- **修复**：`mall.flash.rate-limit-user/global` 配置外部化（`${MALL_FLASH_RATE_LIMIT_USER:5}`），启动参数调大为 5000/50000（已随 14:44 重启生效）。
- **教训**：说「网关无限流」前必须查业务层；参数外部化≠调参，启动时必须真传值。

### BUG-03 Redis/RabbitMQ 未起 → order 启动失败
- **根因链**：Redis 6379 未起 → order 的 flashRedisListenerContainer 必经 Bean 连接被拒 → order 启动失败 → Nacos 反注册 → 8083 不通。
- **处理**：用户手动起中间件后重启，6 服务恢复 200。
- **教训**：start.sh 中间件自检失败不应继续盲目起服务（WSL 版脚本待加 fail-fast）。

### BUG-04 旧 jar 部署
- **现象**：12:30 报告秒杀/下单全废，但 Windows 端源码早已修复。
- **根因**：WSL `~/mall/` 的 jar 只是拷贝时间新（mtime），内容仍是 12-04 旧产物。
- **修复**：重新打包 + `unzip -l` 验证类/配置存在后再部署。
- **教训**：jar 的 mtime 不可信，部署后必须校验内容。

### BUG-05 幂等 key 跨轮重复
- **根因**：`bench_order_${threadNum}_${counter}` 每轮从 1 开始，与历史压测 key 撞车，开跑瞬间大量「幂等命中」假成功。
- **修复**：改为 `bench_${__time(yyyyMMddHHmmss)}_${threadNum}_${counter}`。

### BUG-06 setUp 登录偶发失败（未修）
- **现象**：11:20 一轮 290 万样本 100% 返回 401，登录耗时 1301ms 未提取到 token。
- **判定**：偶发环境问题（非脚本 bug），当前 curl 登录正常。
- **建议**：jmx 加「登录失败即终止测试」防御，避免再产垃圾数据。

---

## 四、验证清单（下轮压测前过一遍）

- [ ] order 进程命令行含 `--mall.flash.rate-limit-user`（当前 5000 ✅）
- [ ] jar 内含 OrderCreatedEvent / OrderCreatedAfterCommitListener / OrderAsyncConfig（已验 ✅）
- [ ] jar 内 application-real.yml 含 hikari maximum-pool-size: 50（打包时间 12:53 ✅）
- [ ] 6 服务 /actuator/health 全 200 + Nacos 实例在册
- [ ] 重压 100 并发：下单失败率、P99、Hikari 日志无 `Connection is not available`
- [ ] 秒杀：429 比例显著下降，严格模式可确认落单
- [ ] 产出干净压测数据供论文「测试」章节引用
