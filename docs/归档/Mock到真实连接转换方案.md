# Mock → 真实连接转换方案（v1.2，已评审）

> 目标：把当前「H2 + 内存 mock + 前端 localStorage mock」的运行形态，平滑切换到「MySQL + Redis + RabbitMQ + Nacos + 前端真实接口」，同时保留 mock 模式一键回退（答辩演示兜底）。
>
> 范围（已与用户确认）：① 后端 5 微服务切 real 模式；② 前端 P1 的 userMock.js / shopMock.js 一并真实化。
>
> 本方案为第一级评审文档。评审通过后：R1/R2 按本方案直接执行；R3（前端真实化，涉及新增接口与表）另出开发文档，二级审核通过后执行。
>
> **评审结论（2026-10-22）**：D1 专用账号 mall（单库 mall_db）✅；D2 RealDataInitializer 复用播种 ✅；D3 保留 mock 清单 ✅；D4 双模式保留 ✅；D5 延后到 R3 开发文档。凭据：MySQL mall/mall@123（库 mall_db，root 密码 root@123 用于授权）、Redis redispass、RabbitMQ 专用账号 mall/mall@123（删除 guest）。批次优先级：先执行 R1+R2（前端 P1 保持 mock）。详细执行见《Mock到真实连接开发文档R1R2.md》。
>
> **二轮评审补充（2026-10-22）**：D6 RabbitMQ 引入范围 = A+B+C 全部采纳 —— A 闭环 q.shop.accept（mall-shop 加 amqp 消费 order.paid 落 Redis 待接单缓存）；B 超时关单改延迟队列（WSL 装 delayed_message_exchange 插件，扫描器降级为回退方案）；C 商家站内消息事件化提前到本轮（t_message + mall-user 订阅订单事件 + 商家端平台消息 Tab 接真实接口）。

---

## 一、现状盘点

### 1.1 后端 mock 分层机制（已探明）

`mall.mock.enabled` 一个开关控制全部条件装配，切换不需要改代码：

| 能力 | mock 模式（enabled=true） | real 模式（enabled=false） |
|---|---|---|
| 数据库 | H2 内存（每服务独立） | MySQL（单库 mall_db，14 张表统一存放） |
| 缓存 | MockCacheService（内存 Map） | RedisCacheService（Redis） |
| GEO 检索 | MockGeoIndex（内存） | RedisGeoIndex（GEORADIUS，兼容 Redis 5.0） |
| 事件总线 | MockEventPublisher（进程内） | RabbitEventPublisher（x.order/x.rider；D6 扩展：q.shop.accept 闭环 + 超时关单延迟队列 + 商家消息事件化） |
| 派单待处理源 | HttpPollingPendingOrderSource（轮询） | MqPendingOrderSource（MQ 消费） |
| 订单超时关单 | @Scheduled 30s 扫描（默认，回退方案） | RabbitMQ 延迟队列（D6-B，mall.order.mq-timeout=true 时启用） |
| 启动播种 | 各服务 DataInitializer（内存/H2 数据） | RealDataInitializer 复用同一播种逻辑（D2 已定） |
| 网关路由 | 直连 localhost:8081-8084 | Nacos 服务发现 lb://mall-* |

各服务 `application-real.yml` 均已存在；依赖（nacos-discovery/amqp/redis/mysql-connector-j）在 pom 中齐备。**代码条件装配已备好，缺的是环境就绪 + 联调验证 + 种子数据。**

### 1.2 real 配置现状与缺口

- 凭据已确认：MySQL `mall/mall@123`（单库 `mall_db`，root 密码 root@123 用于授权）、Redis `redispass`、RabbitMQ 专用账号 `mall/mall@123`（administrator 标签，删除 guest）；本项目非 git 仓库，凭据直接写入 real yml（若日后入库先替换为占位符）。
- mall-dispatch/application-real.yml：MySQL root/root、Redis 空密码 → 需改 mall/mall@123 + redispass，其余已齐（Nacos localhost:8848、直连 user/order URL）。
- mall-user / mall-order / mall-shop 的 real yml：占位符填实；数据库 URL 由 4 库改为统一 `mall_db`。
- mall-gateway/application-real.yml：**缺 mall.jwt.secret + whitelist（严重：real 模式登录会被 401 拦截）**；mall-user real 缺 mall.jwt（会落到 JwtProperties 默认值）→ 均需补，值与 mock 一致。
- 各服务默认 `profiles.active: mock`，real 启动需 `--spring.profiles.active=real`。

### 1.3 中间件现状（已实测）

| 中间件 | 位置 | 状态 |
|---|---|---|
| MySQL 8.0.40 | Windows（3306 监听中） | ✅ 运行中 |
| Nacos | F:\WinData\毕设\nacos | ⏸ 未启动（启动命令 `startup.cmd -m standalone`） |
| Redis 5.0.7 | WSL Ubuntu-20.04 | ✅ 运行中（requirepass=redispass 已配置） |
| RabbitMQ 3.8.3 | WSL Ubuntu-20.04 | ✅ 运行中（当前 guest；R1 建专用账号 mall/mall@123 并删 guest；无 delayed-message 插件 → R1 安装） |
| MySQL mall 账号 | Windows | ⚠️ 账号可登录但无 mall_db 权限 → R1 需 root 授权 |
| Docker Desktop | 已安装 | 停用（本次不用） |

### 1.4 前端 mock 清单与真实接口对照

`src/mock/userMock.js`（13 组）与 `src/mock/shopMock.js`（6 组）。已有真实接口的功能（店铺/菜品/订单/地址 CRUD/派单/评价）不在此列。

| 功能 | 现状 | 真实化方案 |
|---|---|---|
| 首页定位切换 | mock 地址选项 | 接已有 `GET /api/user/address` + 扩展 lng/lat 计算 |
| 搜索热词/联想/热搜榜 | mock | 保留前端 mock（运营数据，无后端意义） |
| 金刚区/频道/分类条 | mock | 保留前端静态配置 |
| 秒杀/神抢手/特价流 | mock | 延后（需营销服务，价值低） |
| 营销标签 | mock | 延后 |
| 神券包购买 | mock | 延后（并入券体系时做） |
| **券体系（我的券/领券中心/选券抵扣/退券）** | mock（localStorage） | **R3 核心：t_coupon/t_user_coupon + 下单计价落库** |
| **收藏** | mock（localStorage） | **R3：t_favorite 表 + 接口** |
| 客服 FAQ/自动回复 | mock | 保留 mock（纯话术，无落库价值） |
| 交易快照 | mock | 保留（可后接订单日志） |
| 我的资产 | mock | 部分接真实（红包数→券表统计） |
| **售后（批次 C 计划）** | 未开发 | **R3：t_after_sale + 独立售后状态机（不动订单状态机）** |
| 商家：平台消息 | mock | **提前到 R2（D6-C）：t_message + mall-user 订阅订单事件 + Messages.vue 平台消息 Tab 接真实接口** |
| 商家：顾客列表 | mock | R3 可选：订单聚合接口 |
| 商家：7 日趋势 | mock | R3 可选：订单聚合接口 |
| 商家：推广活动/店铺可编辑字段 | mock | 延后 |

### 1.5 种子数据缺口（关键风险）

sql/ 下 4 个脚本只有最少量 INSERT（mall_user 2 条、mall_shop 3 条、mall_dispatch 2 条、mall_order 0 条），且为 4 库方案；按单库决策将新建合并脚本 mall_db_schema.sql（旧脚本保留不动）。mock 模式下 DataInitializer 播种的完整数据（测试账号、店铺、分类、菜品、骑手、地址）在 real 模式会缺失 → 切过去页面是空的。**必须补种子（D2：RealDataInitializer）。**

---

## 二、分批执行方案

### R1：基础设施就绪 + 种子数据（预计半天）

1. 启动中间件并固化启动方式：
   - Nacos：Windows 下 `startup.cmd -m standalone`，验证 http://localhost:8848/nacos（默认 nacos/nacos）。
   - WSL Redis/RabbitMQ：`wsl -u root service redis-server start`、`service rabbitmq-server start`；**从 Windows 验证连通**（redis-cli ping / telnet 5672）——WSL2 默认 NAT 模式有 localhost 转发，若不通则改绑定 0.0.0.0 或加端口转发规则。
   - 提供 `scripts/start-infra.cmd`（一键：起 Nacos + WSL 服务）与 `stop-infra.cmd`，重启电脑后一条命令恢复环境。
2. MySQL 建库建表：执行 sql/ 下 4 个脚本；同时创建专用账号 `mall` 并授权 4 库（决策点 D1），或统一用 root（改 yml）。
3. 种子数据（决策点 D2）：推荐给各服务加 `RealDataInitializer`（@ConditionalOnProperty(havingValue="false")，复用 mock 播种代码），real 启动时自动播种，保证两边数据一致；不推荐手写大 SQL（易漂移）。
4. real yml 密码填实（MySQL/Redis 密码写 secrets.local.txt）。
5. 验收：4 个中间件可连通；MySQL 4 库建好；real 模式启动 user 服务能读出种子数据。

### R2：后端切 real 模式联调（预计 1 天）

1. 按序启动（gateway 最后）：user → shop → order → dispatch → gateway，全部带 `--spring.profiles.active=real`。
2. 验证清单：
   - Nacos 控制台看到 5 个服务注册；gateway lb:// 路由连通。
   - 登录/注册（Redis 缓存 token 或用户信息，检查 Redis 有 key）。
   - 店铺列表/详情/菜品（MySQL 落库数据）。
   - 下单 → 支付 → 商家接单 → 出餐 → 派单（**RabbitMQ 链路**：订单事件 → dispatch 消费 → 指派结果回 order）。
   - 骑手上线 + 位置上报 → **Redis GEO** 候选检索（GEORADIUS 生效，Redis 里有 rider 坐标 key）。
   - 超时关单：造一单不支付，验证 **RabbitMQ 延迟队列**（等待成本高，可把延迟时间临时调短验证后还原，或列入弹性项）。
   - 重启任一服务验证 Nacos 无影响（弹性项）。
3. 发现代码缺陷就修（如队列声明、序列化、GEO 半径单位），修改遵循「先备份、mvn clean package 全量验证」。
4. 回归：既有 render_check.mjs 冒烟全绿（前端仍走网关 8080，接口路径不变）。
5. 验收：全链路在 real 模式走通，冒烟全绿；mock 模式回归验证仍可启动（回退确认）。

### R3：前端 P1 真实化（预计 2 个周末，先出开发文档二级评审）

新开发文档需覆盖（此处仅列要点）：

1. 券体系（优先级最高）：
   - 表：`t_coupon`（券模板）、`t_user_coupon`（用户持有：status/expireAt/usedAt/orderNo）。
   - 接口：领券中心列表/领取、我的券（分组）、下单传 `couponId`（CreateOrderDTO 扩展）+ `t_order` 加 `discountAmount/usedCouponId` 字段、取消/售后退券。
   - 前端：userMock.js 券组 9 个函数 → api 层替换，删除 localStorage 逻辑；Checkout/Coupons/CouponManage/OrderDetail/Orders 改真实调用（页面结构不变，只换数据层——mock-first 架构的红利）。
2. 收藏：`t_favorite` + 增删查；FavoriteBtn/Favorites 页换真实接口。
3. 售后：`t_after_sale` + 独立状态机（提交申请→审核→退款→完成，不动订单状态机红线）；批次 C 前端规划直接按真实接口开发（不再 mock）。
4. 消息：`t_message` + 列表/已读/未读数；商家端 Messages 页替换 shopMock。
5. 地址定位：首页定位切换接真实地址列表 + 距离展示（后端已有 lng/lat 字段）。
6. 保留 mock 清单（决策点 D3）：客服话术、金刚区/频道、搜索热词、秒杀、营销标签、神券包、推广、顾客/趋势（延后）——文档中逐项写明保留理由。
7. 降级策略（决策点 D5）：接口异常时回退 mock 数据并在 UI 标注，保证答辩演示不翻车。

### R4：全链路回归 + 文档（预计半天）

1. 冒烟扩展：real 模式启动下跑通全部用例（含券/收藏/售后真实链路）。
2. 更新《项目构建总结.md》第十三节 + 运行手册（5.3 节细化成完整 real 操作手册）。
3. 交付汇报。

---

## 三、决策点评审结果（2026-10-22）

- **D1 MySQL 账号**：✅ 专用账号 `mall/mall@123`，单库 `mall_db`（用户提供，替代 4 库方案）。
- **D2 种子方式**：✅ RealDataInitializer 复用 Java 播种逻辑。
- **D3 保留 mock 清单**：✅ 同意「券/收藏/售后/消息/地址定位」真实化、其余运营展示类保留前端 mock。
- **D4 双模式保留**：✅ mock profile 原样保留可回退。
- **D5 前端降级**：⏳ 延后到 R3 开发文档评审时定。
- **D6 RabbitMQ 引入范围**：✅ A+B+C 全部采纳（A 闭环 q.shop.accept；B 超时关单延迟队列；C 商家站内消息事件化提前到本轮）。
- **批次优先级**：✅ 先执行 R1+R2（后端切 real），前端 P1 保持 mock；R3 开发文档另行评审。

## 四、风险与回退

| 风险 | 应对 |
|---|---|
| WSL2 网络不通/重启后中间件不自动起 | start-infra.cmd 一键拉起 + 连通性自检；必要时给 Ubuntu-20.04 开 systemd 自启 |
| real 启动即失败（中间件未就绪） | 启动脚本按依赖顺序带健康检查；文档写明故障排查表 |
| 切 real 后页面空数据 | R1 种子数据先行；种子失败不进 R2 |
| RabbitMQ 延迟队列等待验证成本高 | 延迟队列改为 D6-B 正式实施项；插件安装失败则回退扫描器（mall.order.mq-timeout 开关控制，无需改代码） |
| WSL 内下载 delayed-message-exchange 插件失败（GitHub 网络） | 走镜像站下载；仍失败则 B 回退扫描器，A/C 不受影响 |
| 答辩临近，real 不稳定 | mock 模式全程保留，演示前可一键切回 |
| H2 中现有演示数据（订单等）无法迁移 | 演示数据由种子脚本重建（R1 产出），接受历史订单清零 |

## 五、执行顺序与工作量

R1（半天）→ R2（1 天）→ R3 开发文档评审 + 实施（2 个周末）→ R4（半天）。周末开发节奏下约 3-4 周完成。已确认按「先 R1+R2」执行，执行文档：《Mock到真实连接开发文档R1R2.md》。R1/R2 与批次 C 无冲突，R3 建议放在批次 C 之后或合并（售后直接按真实接口开发）。

---

评审意见请直接回复本方案：①五个决策点（D1-D5）逐项拍板；②批次优先级是否调整（如答辩时间紧，可先只做 R1+R2，前端 P1 保持 mock）。
