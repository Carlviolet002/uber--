# Mock→真实连接 验收核对报告（R1+R2 静态落地核查）

> 核对时间：2026-10-22 16:38
> 核对范围：《Mock到真实连接转换方案.md》（v1.2 评审）+《Mock到真实连接开发文档R1R2.md》（v1.1）
> 核对方法：**静态文件核查**（读代码/配置/SQL/脚本），未启动中间件、未跑服务联调。
> 结论总览：代码、配置、SQL、脚本（4/5）层面要求基本落实；仅 `smoke-real.mjs` 缺失、`setup-rabbit.cmd` 与文档有实现偏差、mall-shop schema 残留 H2 语法 3 处需修。运行时环境（建库授权/建号装插件/启动联调）需实际执行后才能验收。

---

## 一、项目初步认知

`F:\WinData\毕设qoder\mall` 是一个外卖微服务毕设，技术栈 Spring Boot + Spring Cloud Alibaba(Nacos) + Redis + RabbitMQ + MySQL + Vue3(mall-h5)。

后端多模块：
- `mall-common`：公共（事件总线 EventPublisher、缓存接口、MQ 配置基类）
- `mall-user`(8081) / `mall-shop`(8082) / `mall-order`(8083) / `mall-dispatch`(8084) / `mall-gateway`(8080)
- `mall-sim`：仿真压测（独立）
- 切换核心：`mall.mock.enabled` 一个开关控制全部条件装配（H2+内存mock ↔ MySQL+Redis+RabbitMQ），real 模式靠 `--spring.profiles.active=real` 启动。

前端 `mall-h5`：mock-first 架构，`src/mock/userMock.js`、`shopMock.js` 提供降级数据（R3 才真实化，本次 R1+R2 保持 mock）。

---

## 二、要求落实总览表

| 模块 | 要求项 | 状态 | 证据 |
|---|---|---|---|
| R1 数据库 | mall_db_schema.sql（15表） | ✅ | sql/mall_db_schema.sql 存在，15 表齐全 |
| R1 数据库 | t_message 新建 | ✅ | 第40-51行 |
| R1 数据库 | t_shop.owner_user_id 列 | ✅ | 主库+shop schema.sql 均有 |
| R1 数据库 | MySQL8 语法去 H2 | ⚠️ | 主库已去；**mall-shop schema.sql 残留 `CREATE INDEX IF NOT EXISTS`** |
| R1 种子 | SeedService / RealDataInitializer | ✅ | 三模块均落地，账号/店铺/菜品/骑手数一致 |
| R1 种子 | 旧 sql 文件保留 | ✅ | 4 个旧文件原样存在 |
| R1 配置备份 | 6 yml 改前备份 | ✅ | backup/real-switch-2026-10-22/ 5 文件 |
| R2 配置 | mall-user real yml | ✅ | mall_db+redispass+rabbitmq+jwt |
| R2 配置 | mall-shop real yml | ✅ | mall_db+redispass+rabbitmq |
| R2 配置 | mall-order real yml | ✅ | +user-url/shop-url+delivery-fee+pay-timeout+mq-timeout:true |
| R2 配置 | mall-dispatch real yml | ✅ | guest→mall/mall@123，redispass |
| R2 配置 | mall-gateway real yml | ✅ | +jwt.secret + whitelist |
| R2 配置 | mall-common 无 yml 改动 | ✅ | 无 application-real.yml |
| R2 代码4.1 | 播种抽取 | ✅ | SeedService + DataInitializer薄壳 + RealDataInitializer |
| R2 代码4.2A | mall-shop 加 amqp + q.shop.accept 消费者 | ✅ | ShopPaidOrderConsumer + pending-paid 接口 |
| R2 代码4.2A | order.paid payload 改 Map{orderNo,shopId} | ✅ | OrderService.pay L279 |
| R2 代码4.3B | 延迟队列（x.order.delay） | ✅(⚠️位置) | 在 MqTimeoutConfig 而非 MqConfig（功能等价） |
| R2 代码4.3B | publishDelayed 接口 + Rabbit实现 | ✅ | mall-common EventPublisher |
| R2 代码4.3B | PayTimeoutScanner 回退 + TimeoutCloseConsumer | ✅ | 两扫描器条件装配正确 |
| R2 代码4.4C | order.status.changed 事件 | ✅ | 6 处状态变更+urged 均发布 |
| R2 代码4.4C | mall-user 消息模块 + 4 接口 | ✅ | entity/mapper/service/controller 齐全 |
| R2 代码4.4C | Messages.vue 接真实接口+降级 | ✅ | 真实失败静默回退 shopMock |
| 脚本 | start-infra.cmd | ✅ | Nacos+WSL Redis/RabbitMQ 拉起 |
| 脚本 | setup-rabbit.cmd | ✅(已修) | 已改为幂等 add_user+change_password，与文档 §6 一致 |
| 脚本 | install-delayed-plugin.cmd | ✅ | GitHub+ghproxy 镜像双路 |
| 脚本 | start-real.cmd | ✅ | 5 窗口按序 real 启动 |
| 脚本 | **smoke-real.mjs** | ✅(已补) | 2026-10-22 按 §8 用例生成，覆盖全链路+A/C，B 为弹性项 |

---

## 三、问题清单（需处理）

### 问题1（❌→✅ 已修复）：smoke-real.mjs 已创建
2026-10-22 按文档 §8 用例生成 `mall/scripts/smoke-real.mjs`（Node 原生 fetch，走网关 8080，Bearer token 串联全链路）。覆盖：登录/注册/me/店铺列表/店铺详情+菜品/默认地址/下单/支付/接单/骑手抢单派单/出餐/取餐/送达/确认/评价，外加专项 A（`/api/shop/orders/pending-paid`）与专项 C（`/api/user/messages` 系列）。B 延迟关单作为弹性项，需带 `--delay` 且 yml 设 `mq-timeout=true`+`pay-timeout-minutes=1` 时执行。`node --check` 语法已通过。

### 问题2（⚠️→✅ 已修复）：setup-rabbit.cmd 改为幂等
2026-10-22 已改为：
```
wsl -u root rabbitmqctl add_user mall mall@123 2>nul
wsl -u root rabbitmqctl change_password mall mall@123 2>nul
wsl -u root rabbitmqctl set_user_tags mall administrator
wsl -u root rabbitmqctl set_permissions -p / mall ".*" ".*" ".*"
wsl -u root rabbitmqctl delete_user guest 2>nul
```
`change_password` 与 `delete_user` 加 `2>nul` 容错，无论 mall 账号是否已存在都能跑通，与文档 §6 意图一致且幂等。

### 问题3（⚠️→复核非问题）：mall-shop schema.sql 保留 IF NOT EXISTS 是正确做法
经复核，文档 §3.2「去掉 H2 专属 CREATE INDEX IF NOT EXISTS」针对的是**新建的 MySQL 合并脚本** `mall_db_schema.sql`（MySQL 8 不支持该语法，且只手动跑一次）。而 `mall-shop/src/main/resources/schema.sql` 是给 **H2 mock 模式**用的，每次启动都会执行，必须靠 `CREATE INDEX IF NOT EXISTS` 保证幂等（否则重启即报"索引已存在"）。**因此保留该语法才是对的，无需修改。** 原报告此处判定有误，特此更正。

---

## 四、运行时待验收项（需实际执行，静态无法确认）

以下为文档 R1/R2 执行步骤的运行时验收，需启环境后逐一确认：

1. **MySQL 授权**：`mall` 账号 `SHOW DATABASES` 能看到 `mall_db`（文档 §3.1，需 root root@123 执行 GRANT）。
2. **建表执行**：`mysql ... mall_db < sql/mall_db_schema.sql` 后 15 张表存在。
3. **RabbitMQ**：list_users 仅 `mall(administrator)`、guest 已删；`rabbitmq_delayed_message_exchange` 插件 `[E*]` 启用（装失败应走 B 回退）。
4. **Nacos**：`localhost:8848/nacos` 可登录，5 服务注册 UP。
5. **服务联调**：5 服务 real 启动无 ERROR（MySQL/Redis AUTH/RabbitMQ 建连/Nacos 注册）。
6. **全链路**：下单→支付→接单→出餐→派单→取餐→送达→确认→评价落库；A 支付后 `shop:paid:{shopId}` 含 orderNo 且 q.shop.accept 不堆积；B 不支付订单被延迟队列取消（mq-timeout=true+pay-timeout=1 临时验证）；C shop1 登录 `/api/user/messages` 有订单消息且已读落库。

---

## 五、核对结论

**代码/配置/SQL/脚本层面：R1+R2 的核心要求均已落实**，决策点 D1-D6（含 D6-A/B/C 三项 MQ 扩展）在源码与配置上具备条件。三处核对缺口处理情况（2026-10-22）：
1. ✅ `smoke-real.mjs` 已创建（原问题1）；
2. ✅ `setup-rabbit.cmd` 已改为幂等（原问题2）；
3. ✅ `mall-shop/schema.sql` 的 IF NOT EXISTS 经复核为正确做法，无需修改（原问题3 误报，已更正）。

剩余唯一待办：**实际执行 R1 基础设施就绪 + R2 联调验收**（第四节），需启环境后跑 `start-infra.cmd` → `start-real.cmd` → `node scripts/smoke-real.mjs` 验证。

完成后即可更新《项目构建总结.md》第十三节与运行手册。
