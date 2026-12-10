# Mock → 真实连接 开发文档（R1+R2 后端切换）v1.1

> 前置：方案 v1.2 已评审通过（D1 专用 mall 账号/单库 mall_db、D2 RealDataInitializer、D3 保留 mock 清单、D4 双模式保留、D5 延后 R3、**D6 RabbitMQ 引入范围 A+B+C 全部采纳**）。本开发文档覆盖 R1（基础设施+建库+中间件账号/插件）与 R2（后端 5 服务切 real 联调 + A/B/C 三项 MQ 扩展）。R3（前端 P1 其余真实化）另行出文档评审。
>
> 硬约束：不改动 mock 模式任何行为；不删除任何旧文件（旧 sql/*.sql、各服务 schema.sql、mock 代码全部原样保留）；所有 yml 修改前先备份。

---

## 1. 决策与凭据记录

| 项 | 值 |
|---|---|
| MySQL | 应用账号 `mall` / `mall@123`，单库 `mall_db`（utf8mb4）；root 密码 `root@123`（仅用于 R1 授权，已获用户提供） |
| Redis | WSL 本机 6379，密码 `redispass`（requirepass 已配置，服务运行中） |
| RabbitMQ | 专用账号 `mall` / `mall@123`（tag=administrator，**不使用 guest，建号后删除 guest**）；WSL 本机 5672，3.8.3 运行中；R1 需安装 delayed_message_exchange 插件（D6-B） |
| Nacos | Windows `F:\WinData\毕设\nacos`，standalone，默认无鉴权，localhost:8848，namespace 留空（public） |
| D6 范围 | A 闭环 q.shop.accept（shop 消费 order.paid 落 Redis 待接单缓存）；B 超时关单延迟队列（扫描器降级为回退）；C 商家站内消息事件化（t_message + mall-user 订阅订单事件 + 商家端平台消息 Tab 接真实接口） |
| 凭据存放 | 本项目非 git 仓库，凭据直接写入 application-real.yml；文档注明「若日后入库须先改回占位符」 |

## 2. 代码核对结论（四处关键发现）

1. **超时关单无延迟队列**：`OrderTimeoutService` 的 `@Scheduled(fixedDelay=30000)` 无任何条件注解，`@EnableScheduling` 在 `OrderApplication` 上无条件启用 → 目前 real 模式与 mock 模式共用 30s 扫描器。D6-B 将其改造为「MQ 延迟队列（real）+ 扫描器（mock/回退）」。
2. **MQ 链路已核对**：mall-order `MqConfig`（real 生效）声明 `x.order` + `q.dispatch.assign`（order.created）、`q.shop.accept`（order.paid）；mall-dispatch `MqConfig` 声明 `x.order/x.rider` + `q.dispatch.assign`、`q.order.rider`（rider.assigned）。消费者现状：dispatch 的 `DispatchMqConsumer` ✓、order 的 `RiderAssignedConsumer` ✓。
3. **JWT 配置缺口（最大隐藏雷）**：网关 `JwtAuthFilter` 的 whitelist 来自 `mall.jwt.whitelist`，而 mall-gateway 的 application-real.yml 里**完全没有 mall.jwt 段** → real 模式 whitelist 为空、登录请求被 401 拦截。mall-user real yml 同样缺 mall.jwt（落到 JwtProperties 默认值）。两处都必须补，值与 mock 一致。
4. **q.shop.accept 无消费者 + 事件清单缺口**：`order.paid → q.shop.accept` 队列已声明但全项目无消费者（mall-shop 没有 amqp 依赖），real 模式消息会堆积 → D6-A 闭环。订单服务目前只发布 `order.created`（payload=派单 task 对象）、`order.paid`（payload=orderNo 字符串）、`order.urged` 三个事件，状态流转（接单/拒单/出餐/取餐/送达/取消）不发事件 → D6-C 需要补发 `order.status.changed`，且 order.paid 的 payload 需补 shopId（A 的消费者需要）。

## 3. 数据库（R1）

### 3.1 授权（root root@123 直接执行，无需用户操作）

```sql
CREATE DATABASE IF NOT EXISTS mall_db DEFAULT CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'mall'@'localhost' IDENTIFIED BY 'mall@123';
ALTER USER 'mall'@'localhost' IDENTIFIED BY 'mall@123';
GRANT ALL PRIVILEGES ON mall_db.* TO 'mall'@'localhost';
FLUSH PRIVILEGES;
```

验收：mall 账号 `SHOW DATABASES` 能看到 mall_db（当前看不到，权限缺失已实测确认）。

### 3.2 建表脚本（新文件 sql/mall_db_schema.sql，15 张表）

来源：合并 4 份 schema.sql 全部 DDL + 新增 t_message + t_shop 加列。MySQL 8 语法适配：`CREATE TABLE IF NOT EXISTS`；索引内联/独立 `CREATE INDEX`（去掉 H2 专属 `CREATE INDEX IF NOT EXISTS`）；保留 t_dispatch_config 的 `INSERT ... WHERE NOT EXISTS` 幂等种子。执行：`mysql -h127.0.0.1 -umall -p"mall@123" mall_db < sql/mall_db_schema.sql`。

| 服务 | 表 |
|---|---|
| user | t_user、t_address、**t_message（D6-C 新增）** |
| shop | t_shop（**加 owner_user_id 列**）、t_category、t_dish |
| order | t_order、t_order_detail、t_order_status_log、t_payment_mock、t_review |
| dispatch | t_rider、t_dispatch_record、t_batch_stat、t_dispatch_config |

t_message 设计（D6-C）：

```sql
CREATE TABLE IF NOT EXISTS t_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  receiver_id BIGINT NOT NULL COMMENT '接收者账号ID（商家账号）',
  type VARCHAR(16) NOT NULL COMMENT '消息类型：ORDER_*（订单事件）',
  title VARCHAR(64) NOT NULL,
  content VARCHAR(255) NOT NULL,
  biz_no VARCHAR(64) COMMENT '关联业务单号（订单号）',
  is_read TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0,
  INDEX idx_message_receiver (receiver_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内消息表';
```

t_shop.owner_user_id 说明：商家账号与店铺当前无关联字段（已核对 t_shop 无 owner 列），商家消息投递需要 shop→账号 映射，故加 `owner_user_id BIGINT`；种子：张姐麻辣烫(shop1 账号 id=3)、老王盖浇饭(shop2 同用 shop1 账号，演示账号仅 1 个商家)、校园汉堡店(shop1 账号)。mock 模式 mall-shop 的 schema.sql 同步加该列，保证两模式表结构一致（Shop 实体同步加字段，mock 不受行为影响）。

### 3.3 种子数据（RealDataInitializer，D2）

与 mock DataInitializer 完全一致：user 4 账号（admin/admin123、user1/user123、shop1/shop123、rider1/rider123）+ user1 默认地址；shop 3 店×2 分类×9 菜品（+owner_user_id 填充）；dispatch 骑手 id=4/5/6 + 三条配置；order 无种子。

## 4. 代码改动（R2）

### 4.1 播种逻辑抽取（user/shop/dispatch 各 +2 文件，零改动既有逻辑）

- 新增 `SeedService`（无条件 @Service）：原 DataInitializer 播种方法整体搬入。
- 原 `DataInitializer`（mock）改为薄壳调 SeedService；新增 `RealDataInitializer`（`@ConditionalOnProperty(mall.mock.enabled=false)`）同样调 SeedService。
- 幂等不变：selectCount==0 守卫；骑手显式 id=4/5/6。

### 4.2 A：mall-shop 引入 MQ 闭环 q.shop.accept

- mall-shop/pom.xml：加 `spring-boot-starter-amqp`（mock 模式惰性无影响：消费者与声明均 real-only，与 order/dispatch 现模式一致）。
- 订单服务 `OrderService.pay`：`order.paid` 的 payload 由 orderNo 字符串改为 `Map{orderNo, shopId}`（A 消费者需要 shopId；mock 的 MockEventPublisher 只打日志不受影响）。
- mall-shop 新增 `mq/ShopPaidOrderConsumer`（`@ConditionalOnProperty(mall.mock.enabled=false)`，`@RabbitListener(q.shop.accept)`）：解析 shopId → `RedisCacheService` 写 `shop:paid:{shopId}` set 追加 orderNo（TTL 24h），供商家端待接单加速/演示（Redis key 可观测）。
- mall-shop 新增接口 `GET /api/shop/orders/pending-paid?shopId=`：读上述 Redis set 返回 orderNo 列表（前端本轮不接，R3 可选联动；接口本轮联调验证用）。
- 效果：队列不再堆积；「支付成功 → 商家」成为真正事件驱动链路。

### 4.3 B：超时关单改 RabbitMQ 延迟队列（扫描器降级为回退）

- R1 先装插件（§6）。代码侧：
- mall-order `MqConfig` 增：`CustomExchange x.order.delay`（type=`x-delayed-message`，arg `x-delayed-type=topic`）、`Queue q.order.timeout`、binding `order.timeout`。
- mall-common `EventPublisher` 接口增 `publishDelayed(String routingKey, Object payload, long delayMinutes)`；`MockEventPublisher` 空实现（仅日志）；`RabbitEventPublisher` 经 `MessagePostProcessor` 设置 `x-delay` 头（毫秒），发到 `mall.event.delayed-exchange`（默认 x.order.delay）。
- `OrderService.create`：注入 `@Value("${mall.order.mq-timeout:false}")`，为 true 时 `publishDelayed("order.timeout", orderNo, payTimeoutMinutes)`。
- 拆分扫描器：新增 `PayTimeoutScanner`（`@ConditionalOnProperty(name="mall.order.mq-timeout", havingValue="false", matchIfMissing=true)`），承接原 closeTimeoutOrders 逻辑；`OrderTimeoutService` 保留「已送达待确认自动确认」扫描（无条件，两模式共用）。
- 新增 `mq/TimeoutCloseConsumer`（`@ConditionalOnProperty(mall.order.mq-timeout=true)`，`@RabbitListener(q.order.timeout)`）：查订单仍为 PENDING_PAY 才取消（幂等守卫，已支付订单不受影响），复用现有取消逻辑。
- 回退设计：real yml 去掉 `mall.order.mq-timeout: true` 即回到扫描器，**无需改代码**；插件安装失败即走此回退，A/C 不受影响。

### 4.4 C：商家站内消息事件化（t_message）

- mall-order 补发状态事件：accept / reject / finish-cooking / pickup / deliver / cancel 各状态变更处 `publish("order.status.changed", Map{orderNo, shopId, status, statusName})`；urged 事件已有。
- mall-user/pom.xml：加 `spring-boot-starter-amqp`。
- mall-user 新增 `mq/UserMqConfig`（`@ConditionalOnProperty(mall.mock.enabled=false)`）：声明复用 `x.order` 交换机 + 新队列 `q.user.message`，binding `order.#`（幂等声明，与 order 服务不冲突）。
- mall-user 新增 `mq/MessageConsumer`（`@ConditionalOnProperty(mall.mock.enabled=false)`，`@RabbitListener(q.user.message)`）：按事件类型生成 t_message 投递给店铺 owner 账号——order.created「收到新订单，等待顾客支付」、order.paid「顾客已支付，请尽快接单」、order.urged「顾客催单啦」、order.status.changed「订单状态更新：xxx」。receiver 解析：payload 有 shopId → 查 t_shop.owner_user_id。
- mall-user 新增消息模块：entity Message / mapper / service / controller；接口 `GET /api/user/messages`（分页+未读数）、`GET /api/user/messages/unread-count`、`PUT /api/user/messages/{id}/read`、`PUT /api/user/messages/read-all`（按当前登录账号过滤）。
- 前端 `Messages.vue`：平台消息 Tab 由 shopMock 换真实接口（列表/已读/未读徽标）；保留降级——真实接口失败（mock 模式后端无此接口）自动回退 shopMock 数据（D5 降级策略在消息页的局部试点，答辩演示双保险）；顾客消息 Tab 已真实不动。
- mock 模式零影响：消费者/队列声明 real-only；shopMock 文件保留作降级源。

## 5. 配置改动（R2，6 个文件）

改动前全部备份到工作区 `backup\real-switch-2026-10-22\`。

| 文件 | 改动内容 |
|---|---|
| mall-user/application-real.yml | url→`jdbc:mysql://localhost:3306/mall_db?...`；redis password→`redispass`；**新增 rabbitmq 段**（host localhost/5672、mall/mall@123）；新增 `mall.jwt.secret`（与 mock 同值）+ `ttl-minutes: 4320` |
| mall-shop/application-real.yml | url→mall_db；redis password→`redispass`；**新增 rabbitmq 段**（mall/mall@123，A 需要） |
| mall-order/application-real.yml | url→mall_db；redis password→`redispass`；rabbitmq username→`mall`、password→`mall@123`；补显式 `mall.services.user-url/shop-url`、`mall.order.delivery-fee: 5.00`、`pay-timeout-minutes: 15`；**新增 `mall.order.mq-timeout: true`（B 启用，插件失败时删除此行即回退）** |
| mall-dispatch/application-real.yml | url→mall_db；username→`mall`、password→`mall@123`；redis password→`redispass`；rabbitmq username→`mall`、password→`mall@123`（原 guest/guest） |
| mall-gateway/application-real.yml | 新增 `mall.jwt.secret`（与 mock 同值）+ `whitelist: /api/user/login,/api/user/register,/api/dispatch/rider/login`（**不补则 real 模式登录 401，必改项**） |
| mall-common 无 yml 改动 | publishDelayed 的延迟交换机走默认值 `mall.event.delayed-exchange: x.order.delay`（可不配，文档注明可覆盖） |

JWT 统一值：secret = `mall-dispatch-bishe-jwt-secret-key-2026-carl-ok-1234567890`，ttl-minutes = 4320（两模式 token 互通）。

## 6. 脚本（scripts/ 新增 5 个）

- `start-infra.cmd`：Nacos（`cd /d F:\WinData\毕设\nacos\bin && startup.cmd -m standalone`）+ 幂等拉起 WSL Redis/RabbitMQ + 8848/6379/5672 连通自检提示。
- `setup-rabbit.cmd`（R1 一次性）：`wsl -u root rabbitmqctl add_user mall mall@123 && set_user_tags mall administrator && set_permissions -p / mall ".*" ".*" ".*" && delete_user guest`，最后 `rabbitmqctl list_users` 验证。
- `install-delayed-plugin.cmd`（R1 一次性，D6-B）：WSL 内下载 `rabbitmq_delayed_message_exchange-3.8.0.ez`（GitHub releases，失败自动换 ghproxy 镜像）→ 复制到 `/usr/lib/rabbitmq/lib/rabbitmq_server-3.8.3/plugins/` → `rabbitmq-plugins enable rabbitmq_delayed_message_exchange` → `service rabbitmq-server restart` → `rabbitmq-plugins list` 验证含 `[E*]` 标记。
- `start-real.cmd`：按序开 5 窗口起服务（user→shop→order→dispatch→gateway，`mvn spring-boot:run -Dspring-boot.run.profiles=real`）；mvn 不在 PATH 时回退 IDEA real Run Configuration（写入运行手册）。
- `smoke-real.mjs`：Node 冒烟，见 §8。

## 7. 执行步骤与验收

### R1（约半天）

1. §3.1 授权（root root@123）→ 验收：mall 账号可见 mall_db。
2. §3.2 建表 → 验收：15 张表。
3. `setup-rabbit.cmd` → 验收：list_users 只有 mall（administrator），guest 已删。
4. `install-delayed-plugin.cmd` → 验收：plugins list 显示 delayed 插件已启用；**失败则记录并走 B 回退（代码不受影响）**。
5. 启动 Nacos → 验收：http://localhost:8848/nacos 可登录（nacos/nacos）。
6. Windows 侧连通 6379/5672（WSL2 localhost 转发，不通则 netsh portproxy）。

### R2（约 2 天，含 A/B/C）

1. 备份 6 个 real yml → 按 §5 修改。
2. 落地 §4 代码（4.1 播种 + 4.2A + 4.3B + 4.4C）→ 根 pom `mvn clean package -DskipTests` 全模块编译验证。
3. `start-infra.cmd` → `start-real.cmd`，观察各窗口日志无 ERROR（重点：MySQL、Redis AUTH、RabbitMQ 建连/账号认证、Nacos 注册）。
4. 逐项验证（§8 冒烟 + 专项）：
   - Nacos 服务列表 5 个 UP；网关 8080 登录（admin/admin123）出 token、/api/user/me 200。
   - 店铺/菜品：MySQL 种子 3 店 9 菜。
   - 全链路：下单→支付→接单→出餐→派单→骑手取餐→送达→确认→评价；t_dispatch_record、t_review 落库。
   - **A**：支付后 Redis `shop:paid:{shopId}` 含 orderNo；RabbitMQ 管理台 q.shop.accept 消息数归零（无堆积）。
   - **B**：起一单不支付，~90s 内被延迟队列自动取消（pay-timeout-minutes=1 临时验证，验后还原 15）；再验回退——去掉 mq-timeout 开关重启后扫描器照常工作。
   - **C**：shop1 登录 `GET /api/user/messages` 有「新订单/已支付/催单」消息；未读数正确；标记已读落库；Messages.vue 平台消息 Tab 显示真实数据。
   - Redis GEO key、幂等 key 抽查；MQ 交换机/队列声明完整。
5. 前端冒烟：mall-h5 `npm run dev`（5173 代理 8080）→ 登录、首页、店铺、下单、商家端消息页；券/收藏等 P1 页面仍 localStorage mock（D3 预期）；render_check.mjs（mock 回归）保留。
6. 回退验证：停 5 服务无参重启（mock profile）→ H2 全链路可用（含订单超时扫描器）；「一键回退」步骤写入运行手册。
7. 验收总结 + 更新《项目构建总结.md》第十三节。

## 8. 冒烟用例（smoke-real.mjs）

1. login 成功/失败（401 兜底）；2. register；3. me；4. shops=3 店；5. shop detail 9 菜；6. address 默认地址；7. 下单→orderNo；8. 支付→状态流转；9. 商家接单→出餐；10. 派单指派（t_dispatch_record）；11. 骑手上线/取餐/送达；12. 确认收货→评价落库；13. **A：GET /api/shop/orders/pending-paid 含 orderNo**；14. **C：GET /api/user/messages（shop1）按序含订单消息 + 已读流转**；15. B 延迟关单（弹性项：mq-timeout=true + pay-timeout-minutes=1 时执行，常规回归跳过）。

## 9. 风险与回退

| 风险 | 应对 |
|---|---|
| mall 账号无 mall_db 权限 | §3.1 授权前置（root root@123 在手，可直接执行） |
| delayed 插件下载失败（GitHub 网络） | 镜像站重试；仍失败 → 去掉 mall.order.mq-timeout 开关回退扫描器，A/C 不受影响 |
| WSL2 端口 Windows 不通 | netsh portproxy 或 wsl 配置调整，写入手册 |
| real 启动报错（连接/认证） | 逐服务日志定位；故障排查表写入手册；mock 模式不受影响 |
| Nacos 起不来（8848 被占） | netstat 查占用；standalone 内存参数调整 |
| t_shop 加列影响 mock 模式 | mall-shop schema.sql 同步加 owner_user_id 列，实体加字段（默认值 null 不破坏现有逻辑），先备份再改 |
| 答辩前 real 不稳定 | D4：mock 全程保留，无参启动即回退 |
| 历史演示订单清零 | 接受；演示数据由种子 + 现场全链路重建 |

## 10. 完成后文档更新清单

1. 《项目构建总结.md》第十三节：real 切换 + D6 A/B/C 实施记录。
2. 运行手册：real 操作手册（启动顺序、账号、RabbitMQ 账号/插件、故障排查、回退步骤）。
3. 方案 v1.2 已含全部评审结论，无需再改。
