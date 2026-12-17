# MEMORY.md — 长期记忆（2026-12-11 更新拓扑）

## 项目认知
- `F:\WinData\毕设qoder` = mall 多模块外卖微服务：user(8081)/shop(8082)/order(8083)/dispatch(8084)/gateway(8080)/chat(8085) + common/sim/h5。Maven 根 = `mall/pom.xml`（8 模块）。⚠️ 不是黑马点评/苍穹外卖。
- 栈：Spring Boot 3.2.5 / Cloud 2023.0.2 / Alibaba 2023.0.1.2 / Java 21 / MyBatis-Plus 3.5.5 / jjwt 0.12.5 / Resilience4j 2.1.0 / RabbitMQ(x-delayed-message) / Redis / Nacos；前端 Vue3+Vant+Vite+Pinia。
- 双模：profile + `mall.mock.enabled`。mock=H2 零中间件；real=MySQL/Redis/RabbitMQ/Nacos（`--spring.profiles.active=real`）。网关 mock 直连 `localhost:808X`、real 用 `lb://mall-xxx`。
- 前端：`/user` 由 `UserLayout.vue` 包裹，4 Tab + 二级页 children → 底部 Tab 常驻。`UserTabbar.vue` 遗留勿用。纯移动端 750px。

## ⛔ 交互红线
- 禁止私自跑服务/打包（java -jar、Maven 打包、起中间件、前端 dev/build）必须先问用户确认。纯读操作可直接做。

## 运维铁律
- 🔴 jar 文件锁：重打包前停对应 java 进程，否则 clean 删不掉 jar。dispatch fat jar = `*-exec.jar`。
- SERVER__PORT=14328 会被绑成 server.port → 启动前 `set SERVER__PORT=`，显式 `--server.port=808X`。
- 中文乱码：`chcp 65001`，java 加 `-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8`。
- 🔴 PS5.1 `Start-Process` 带 Redirect + Hidden 会报错且进程没起来 → 用 `--logging.file.name=logs/<svc>.log`。
- 打包（在 mall/）：`mvn -o clean package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway,mall-chat -am -Dmaven.repo.local=F:/WinData/vscode/maven3.9.9/local-maven-repository`。
- spring-boot:run 前置：先 `mvn -o install -DskipTests -pl mall-common -am`。
- 两个 start-real.cmd：根目录（fat jar 版，用户多指此份）/ mall/scripts（mvn 版）。
  - 根目录版已重写：`start-real.cmd` 普通 real / `start-real.cmd sharding` 分片；含 jar 检查、
    端口占用检查、中间件自检（缺则自动起 Nacos/调 WSL 起 Redis+RabbitMQ）、顺序启动 8s 间隔、日志落 `mall/<svc>/logs/`。
- 🔴 **netstat 查不到 Docker 映射的端口**：3307 由 Docker Desktop 经 WSL2 端口转发，netstat 只显示
  ESTABLISHED 没有 LISTENING → 用 netstat 判活会误判 ds1 未启动。检测要「netstat + `docker ps --format "{{.Ports}}"`」双探测。
- 🔴 **PowerShell 做端口探测不可靠**：`TcpClient.ConnectAsync().Wait()` 在用户 CMD 环境里整条命令
  可能异常返回非 0（被 `>nul 2>&1` 吞掉），导致所有端口都判 DOWN。已弃用。
- 🔴 **.cmd 必须 CRLF 换行**：用 LF 写批处理，`goto` 会跳转失败并从头重跑 → 无限循环刷屏。
  写完 .cmd 一定要转 CRLF 无 BOM（`[IO.File]::WriteAllBytes` + `UTF8Encoding($false)`）。
- 验收：`node mall/scripts/smoke-real.mjs`（网关 8080，35 项，实测 35/35）。
- Nacos 8848/9848/7848；Nacos+MySQL 在 Win，Redis+RabbitMQ 在 WSL。判活 `/actuator/health`；java 进程 `Get-CimInstance Win32_Process -Filter "Name='java.exe'"`。
- real 库 `localhost:3306/mall_db` / mall / mall@123。
- ⚠️ dispatch.mode=auto 自动抢单 ~250ms，smoke 手动 grab 会 403 → 验收用 manual。

## 混合部署
- ⚠️ `.wslconfig` = networkingMode=mirrored：WSL 与 Win 共享 IP（192.168.0.123）。mirrored 下所有服务一律用 `127.0.0.1`；NAT 才用 resolv.conf nameserver（10.255.255.254 是假 DNS）。
- jar 在 WSL `~/mall/`，11-19 16:10 全链路验证通过（6 服务 UP、Nacos 6 实例、网关 200、登录返回 token）。
- 🔴 往 WSL 写含 `$` 脚本必须 base64 传输；`wsl bash -c 'cat>file<<EOF'` 会提前展开变量。
- 🔴 后台保活用 `setsid ... & disown`；用户自己 WSL 终端跑 start.sh 最稳。
- 注册 IP 取错加 `--spring.cloud.nacos.discovery.ip=$(hostname -I | awk '{print $1}')`。
- JMeter 目标填 `http://localhost:8080`。

## 架构亮点（smoke 35/35）
- OP-1 Nacos 服务发现（开关 mall.services.use-nacos，失败回退 url）；OP-2 ResilienceTemplate timeout3000/retry2；OP-3 Outbox 同事务 + @Scheduled 投递；OP-4 按 id 锁懒建档；OP-5 actuator+prometheus；OP-6 GeoNearestStrategy + 匈牙利批量指派；OP-7 Cache-Aside TTL 600/300/120；OP-8 uniq_token 幂等；OP-9 Nacos Config 默认关；OP-10 索引 idx_order_status_ctime。
- 事件驱动、x-delayed-message 延迟关单、mock/real 双模。

## 聊天模块 mall-chat
- 8085，STOMP over WS `/ws/chat`，应用前缀 /app，广播 `/topic/session/{sessionId}`。自解 JWT 鉴权。
- 真三方群聊（一单一群），会话键仅 order_id；群成员表 t_chat_session_member（role+identity_id 唯一，last_read_message_id 游标），消息加 sender_role。
- 🔴 未读 = 群内 id>游标 且 sender≠自己；markRead 推进游标。
- 🔴 接单自动入群：OrderService.assign() 后调 POST /internal/chat/group/join（role=RIDER），失败仅 warn。
- 网关 /api/chat/** + /ws/chat** → mall-chat。
- 🔴 read 保留字坑：属性必须 isRead（列 is_read），否则 500；ChatMessageVO.read 保留 API 字段名。
- 🔴 ChatContext：USER=userId；SHOP/RIDER=peerId（非 userId）。
- 标题 GET /chat/session/{id}/info 返回 {orderNo,shopId,shopName}。
- 未做：M4 Redis pub/sub 多实例 fan-out。

## 神抢手/秒杀（生产级）
- mall-order flash 包：FlashController/FlashMerchantController/FlashAdminController，WS /ws/flash?token=。
- Redis+Lua 原子扣减/回补 + MQ 异步落单 + WS 推送 + 对账 + 幂等 + 网关限流。表 t_flash_activity/item/stock/grab_log（sql/011_flash.sql）。
- 🔴 real flash 表曾遗留，迁移 sql/015_flash_table_fix.sql 已执行；表结构变更后必须重启 order JVM 清 MyBatis-Plus 列元数据缓存。
- 🔴 内部直连别带 `/api`（正确 `/shop/**`）。admin 列表用 listByActivityForAdmin（全状态），别复用用户端只看已上架查询。
- 前端 api/flash.js 17 函数 + useFlashWs.js 单例。

## 分库分表（2026-12-11 升级为三实例四库）
- 双 Docker 实例双分片：ds0=3307 / ds1=3308（订单/聊天消息/outbox 分片表）；3306 本机只放业务小表（single 兜底指向新数据源 `biz`，env MALL_SHARD_BIZ）。start-real.cmd 已同步探测 3308。
- 🔴 t_outbox 按 user_id 与 t_order **同基因分片**（COMPLEX+OrderGeneShardingAlgorithm，行键 user_id），enqueue 挪回 persistOrder 主事务 → 单连接原子写 t_order+t_outbox；OutboxService 投递 UPDATE 按基因分组、带 user_id 精准路由。3306 旧 t_outbox（全 status=1）保留不迁、仅加 user_id 列；3307/3308 空 t_outbox_0/1（sql/016_outbox_sharding.sql）。
- 🔴 **biz(3306) 上必须没有 t_outbox 单表**：否则与分片规则的同名逻辑表冲突，ShardingSphere 报 `Table or view 't_outbox' does not exist`、下单 500。已将旧表改名为 t_outbox_bak_20261211（16:53 实测修复）。
- 广播表统一以 3306 为源（t_chat_session 30 / member 81 三库一致）；3307 t_order_0=80097、3308 t_order_1=1（均为 user_id=2 压测数据分布，不是故障）。
- ⚠️ 启动环境坑：WorkBuddy 会话注入 SERVER__PORT=5905（抢 Nacos 端口），起 Nacos/服务前必须清该变量；git bash 的 GNU timeout 劫持 `timeout /t`（start-real.cmd 已前置 System32 修复）；WSL 起中间件用 `wsl -u root bash -c "service ... start"`；MySQL CLI 执行含中文注释 DDL 会报语法错，用纯 ASCII DDL。
- 状态：代码+数据迁移+35/35 单测+打包已完成；全链路启动验证因会话中断未完成（Nacos 已起、6 服务未起、smoke 未跑）。

## 分库分表（2026-12-04 已落地并完成数据迁移，历史拓扑：ds0=3306/ds1=3307，已被上方 12-11 拓扑取代）
- 双实例双分片：ds0=3306 / ds1=3307（用户本机 Docker 起的 3307，MySQL 8.0.46）；`--spring.profiles.active=real,sharding` 启用。
- profile 文件已改名 `application-sharding.yml`（原 real-sharding 是错的，Spring 读不到）。
- 主键全部改雪花 `ASSIGN_ID`（订单/明细/抢购流水/聊天消息/会话/群成员），分片表 id 已去 AUTO_INCREMENT。
- 单片 UNIQUE：`uk_order_no` / `uk_uniq_token`（基因法保证同 user 同片 → 单片唯一=全局唯一）。
- 订单号 **21 位** = 14 时间戳 + 6 随机 + 1 基因（末位=user_id%2）；3 次重试兜底撞号。
- 🔴 19 位雪花下发前端必须转字符串：已在 ChatMessageVO/SessionVO/OrderVO/OrderDetail 加 ToStringSerializer；前端 ChatRoom 用 `cmpId`（先比长度再字典序）替代 Number 比较。
- 🔴 迁移存量订单号必须用窗口函数重写（同秒仅 900 随机，压测数据必撞 uk_order_no）；导出用 `mysql -N` 否则列名表头污染 SQL。
- 数据现状：全部 80086 单均为 user_id=2 压测数据 → 落 ds0；ds1 订单表空是数据分布而非故障。广播表两边一致 22/59。`t_order_bak` 保留（有主键）。
- 🔴 **ShardingSphere 必须用 5.5.2（`shardingsphere-jdbc` 聚合包）**，不能用 5.4.1：
  5.4.1 锁 snakeyaml 1.33（内部 `new Representer()`），Spring Boot 3.2.5 用 snakeyaml 2.2
  （Boot 需要 2.x 的 `inspector.TagInspector`）→ 分片启动 `NoSuchMethodError`，降到 1.33 又让 Boot
  的 application.yml `NoClassDefFoundError`。5.5.2 的 snakeyaml 正是 2.2，两边对齐。
- 🔴 **分片规则改为编程式**（`ShardingSphereDataSourceFactory` + `HikariDataSource`），yaml 已删：
  5.4.1 的 `YamlShardingSphereDataSourceFactory` 在 Boot3 环境不可用。5.5.2 下编程式才稳。
- 🔴 **单表兜底必须 `new SingleRuleConfiguration(List.of("*.*"), "ds0")`**：只 setDefaultDataSource
  不生效，未声明表会落到无序首数据源（实测落到 ds1 → t_outbox 表不存在）。
- 🔴 **不能用 `STANDARD + MOD`** 配普通 tables：报 `can not use auto sharding algorithm`；
  已改为 `COMPLEX + 自定义算法`（order: OrderGeneShardingAlgorithm；chat: ChatSessionShardingAlgorithm）。
- 5.5.2 包路径变更：`broadcast.config.*`、`infra.algorithm.core.config.*`、`single.config.*`（去掉了 api 段）。
- ✅ 已用探针实测（临时测试，已删）：单表 t_outbox=160095 / t_order(user_id=2)=80086 /
  detail=80108 / 广播=22 / chat session_id 分片=2、1，日志 `Actual SQL: ds0 ::: SELECT ... FROM t_order_0`。
- 待做：起服务 + nginx 8086 端到端；`smoke-real.mjs` 不覆盖分片。

## 其它
- 配置外部化 `${ENV:默认}`；多端位掩码 t_user.roles(USER1/SHOP2/RIDER4/ADMIN8)；种子 admin/admin123、user1/user123、shop1/shop123、rider1/rider123。
- 到店自提 deliveryType=DELIVERY|PICKUP；店铺品类 t_shop.category_name（sql/012）；多个 sql 迁移已执行。
- 管理端 AdminOrderController/SimCompareController；非 ADMIN 403。
- 教训：进度判断必须 ls/读实际代码 + build 验证，不能只信文档或陈旧记忆。
