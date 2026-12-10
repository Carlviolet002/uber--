# mall 外卖平台 — 数据库设计文档

> 项目：`F:\WinData\毕设qoder\mall` ｜ 本文基于 `sql/` 全部 16 个 SQL 文件、5 个模块 `schema.sql`、21 个实体类与 Mapper 实际核实。
> ORM：MyBatis-Plus（`BaseMapper<T>` + LambdaQueryWrapper，**无 mapper XML**）。

---

## 一、数据库总体

| 项 | 结论 |
|---|---|
| Mock 模式 | **H2 内存库**，`MODE=MySQL`、`DB_CLOSE_DELAY=-1`、`DATABASE_TO_LOWER=TRUE`；`spring.sql.init.mode=always`，启动即执行各模块 `schema.sql` |
| Mock 库名 | **多库隔离**：`mall_user`、`mall_shop`、`mall_order`、`mall_dispatch`、`mall_chat`（各模块独立 H2 实例） |
| Real 模式 | **MySQL 8**，**统一单库 `mall_db`**（5 个业务模块指向同一库，便于跨模块 JOIN/事务），`sql.init.mode=never` |
| 连接参数 | `MALL_MYSQL_URL` 默认 `jdbc:mysql://localhost:3306/mall_db?...`；用户 `mall` / 密码 `mall@123`；时区 `Asia/Shanghai` |
| 逻辑删除 | 全局 `logic-delete-field: deleted`，删除值 1 / 未删 0（`@TableLogic`） |
| 种子数据 | Real 由 `RealDataInitializer` 启动调 `SeedService.seed()` 幂等播种（4 账号 + 地址 + 3 骑手等），**不依赖 SQL 文件里的 INSERT** |

> ⚠️ 历史差异：`sql/mall_user.sql` 等 4 份文件写的是 `CREATE DATABASE mall_xxx`（分库设计），但 real 已统一为单库 `mall_db`，这 4 份属于**遗留分库 DDL**，不是当前 real 启动路径。

---

## 二、SQL 文件清单（`mall/sql/`）

| 文件 | 作用 | 类型 |
|---|---|---|
| `mall_db_schema.sql` | real 统一库基础 DDL（脚本头称"15 张表"，实际 16 个 CREATE TABLE） | 基础建表 |
| `mall_user.sql` | 用户域遗留分库 DDL + 4 账号种子 | 遗留 |
| `mall_shop.sql` | 商家域遗留分库 DDL + 3 店 6 类 9 菜种子 | 遗留 |
| `mall_order.sql` | 订单域遗留分库 DDL | 遗留 |
| `mall_dispatch.sql` | 派单域遗留分库 DDL + 种子 | 遗留 |
| `003_add_roles.sql` | t_user 加 `roles BIGINT` 位掩码，按 legacy role 回填 | 迁移 |
| `004_order_uniq_token.sql` | t_order 加 `uniq_token` + `uk_uniq_token` | 迁移 |
| `005_order_indexes.sql` | t_order 加 `idx_order_status_ctime(status, create_time)` | 迁移 |
| `006_outbox.sql` | 建 `t_outbox` 事务消息表 | 迁移 |
| `007_admin_review.sql` | t_review 加审核字段 | 迁移 |
| `008_delivery_type.sql` | t_order 加 `delivery_type`（外卖/自提） | 迁移 |
| `011_chat.sql` | 建聊天会话/消息表（双人版） | 迁移 |
| `011_flash.sql` | 神抢手 4 表 + t_order 秒杀溯源列 | 迁移 |
| `012_shop_category.sql` | t_shop 加 `category_name`，按金刚区 9 分类新增 27 家店 | 迁移 |
| `013_chat_group.sql` | 一单一群改造：成员表、sender_role、已读游标 | 迁移 |
| `015_flash_table_fix.sql` | 修复 real 遗留 1.0 秒杀表：备份 `_bak_20261117` 后 DROP 重建 4 表 | 破坏性修复 |

> 各模块另有 `src/main/resources/schema.sql`（H2 mock 用），real 表结构以 `mall_db_schema.sql` + 迁移脚本为准。

---

## 三、表总览（23 张业务表）

| # | 表名 | 中文含义 | 模块 |
|---|---|---|---|
| 1 | `t_user` | 用户/账号表（多角色位掩码） | user |
| 2 | `t_address` | 收货地址表 | user |
| 3 | `t_message` | 站内消息表（仅 real） | user |
| 4 | `t_shop` | 商家/店铺表 | shop |
| 5 | `t_category` | 菜品分类表 | shop |
| 6 | `t_dish` | 菜品表 | shop |
| 7 | `t_order` | 订单主表 | order |
| 8 | `t_order_detail` | 订单明细（菜品快照） | order |
| 9 | `t_order_status_log` | 订单状态流转日志 | order |
| 10 | `t_payment_mock` | 模拟支付流水 | order |
| 11 | `t_review` | 订单评价表（含平台审核/回复） | order |
| 12 | `t_outbox` | Outbox 事务消息表 | order |
| 13 | `t_rider` | 骑手运营数据表 | dispatch |
| 14 | `t_dispatch_record` | 派单记录表（策略消融） | dispatch |
| 15 | `t_batch_stat` | 批次统计表 | dispatch |
| 16 | `t_dispatch_config` | 派单运行期配置表 | dispatch |
| 17 | `t_chat_session` | 聊天会话表（一单一群） | chat |
| 18 | `t_chat_message` | 聊天消息表 | chat |
| 19 | `t_chat_session_member` | 群聊成员表（已读游标） | chat |
| 20 | `t_flash_activity` | 神抢手活动表 | order |
| 21 | `t_flash_item` | 神抢手活动项（商家报名配置） | order |
| 22 | `t_flash_stock` | 神抢手库存账本（乐观锁） | order |
| 23 | `t_flash_grab_log` | 神抢手抢购去重/流水 | order |

> 另有 4 张 `_bak_20261117` 备份表（015 执行后存在于 real 库），不计入业务表。
> 所有表主键均为 `BIGINT AUTO_INCREMENT PRIMARY KEY`，**除 t_user 为 `IdType.INPUT`**（雪花 ID 由应用注入）。

---

## 四、核心表字段详解

### 4.1 用户域

**t_user**（`sql/mall_user.sql` + `003_add_roles.sql`）

| 字段 | 类型 | 非空 | 默认 | 索引 | 含义 |
|---|---|---|---|---|---|
| id | BIGINT AUTO PK | Y | — | PK | 主键（实体 `IdType.INPUT` 支持雪花 ID） |
| username | VARCHAR(32) | Y | — | **UNIQUE** | 用户名/登录名 |
| password | VARCHAR(100) | Y | — | — | BCrypt 密码 |
| nickname | VARCHAR(32) | N | — | — | 昵称 |
| phone | VARCHAR(16) | N | — | — | 手机号 |
| role | VARCHAR(8) | Y | 'USER' | — | legacy 单值角色 |
| roles | BIGINT | Y | 1/0→回填 | — | **角色位掩码** USER=1/SHOP=2/RIDER=4/ADMIN=8 |
| create_time / update_time | DATETIME | Y | CURRENT_TIMESTAMP | — | 时间 |
| deleted | TINYINT | Y | 0 | — | 逻辑删除 |

**t_address**：`id` PK；`user_id BIGINT`（`idx_address_user`）；`receiver_name`/`receiver_phone` VARCHAR；`lng`/`lat` DOUBLE；`detail` VARCHAR(255)；`is_default TINYINT DEFAULT 0`；时间字段；`deleted`。

**t_message**（仅 real）：`id` PK；`receiver_id BIGINT`（`idx_message_receiver`，= t_shop.owner_user_id）；`type VARCHAR(16)`（ORDER_CREATED/PAID/URGED/STATUS）；`title`/`content`；`biz_no`（订单号）；`is_read TINYINT DEFAULT 0`；`create_time`；`deleted`。

### 4.2 商家域

**t_shop**：`id` PK；`name` VARCHAR(64)；`address` VARCHAR(255)；`lng`/`lat` DOUBLE（取货点）；`phone`；`category_name VARCHAR(64)`（金刚区 9 分类）；`status TINYINT DEFAULT 0`（0 打烊/1 营业）；`owner_user_id BIGINT`（归属商家账号，站内消息映射）；时间字段；`deleted`。

**t_category**：`id` PK；`shop_id`（`idx_category_shop`）；`name` VARCHAR(64)；`sort INT DEFAULT 0`；时间字段；`deleted`。

**t_dish**：`id` PK；`shop_id`（`idx_dish_shop`）；`category_id`（`idx_dish_category`）；`name` VARCHAR(64)；`price DECIMAL(10,2)`；`image`；`status TINYINT DEFAULT 0`（0 停售/1 起售）；`sold_out TINYINT DEFAULT 0`；时间字段；`deleted`。

### 4.3 订单域（核心）

**t_order**（`sql/mall_db_schema.sql` + `Order.java`）

| 字段 | 类型 | 非空 | 默认 | 索引 | 含义 |
|---|---|---|---|---|---|
| id | BIGINT AUTO PK | Y | — | PK | 主键 |
| order_no | VARCHAR(32) | Y | — | **UNIQUE** | 订单号 |
| uniq_token | VARCHAR(64) | N | — | **UNIQUE**(`uk_uniq_token`) | 幂等令牌 |
| user_id / shop_id | BIGINT | Y | — | `idx_order_user` / `idx_order_shop` | 下单用户/商家 |
| address_lng / address_lat | DOUBLE | Y | — | — | 送达地址**快照** |
| status | TINYINT | Y | 1 | `idx_order_status` | 订单状态（见状态机） |
| total / pay_amount | DECIMAL(10,2) | Y | — | — | 总额/实付 |
| delivery_fee | DECIMAL(10,2) | Y | 0.00 | — | 配送费 |
| delivery_type | VARCHAR(16) | Y | 'DELIVERY' | — | DELIVERY 外卖 / PICKUP 自提 |
| created_at | DATETIME | Y | CURRENT_TIMESTAMP | `idx_order_created` | 下单时间 |
| pay_at / accept_at / assign_at / pickup_at / deliver_at / cancel_at | DATETIME | N | — | — | 各节点时间 |
| rider_id | BIGINT | N | — | `idx_order_rider` | 接单骑手 |
| create_time / update_time | DATETIME | Y | CURRENT_TIMESTAMP | — | 记录时间 |
| deleted | TINYINT | Y | 0 | — | 逻辑删除 |
| cook_time / delivered_time / confirm_time | DATETIME | N | — | — | 出餐/送达/确认时间 |
| urge_count / urge_last_time | INT / DATETIME | N | 0 / — | — | 催单 |
| remark | VARCHAR(255) | N | — | — | 订单备注 |
| tableware | INT | N | 1 | — | 餐具份数 |
| expect_time | VARCHAR(50) | N | — | — | 期望送达时间 |
| reviewed | TINYINT | N | 0 | — | 是否已评价 |
| activity_item_id / flash_price | BIGINT / DECIMAL(10,2) | N | — | — | 秒杀溯源（非秒杀单 NULL） |

**t_order_detail**：`id` PK；`order_id`（`idx_detail_order`）；`dish_id`；`dish_name`（**快照**）；`num INT`；`unit_price DECIMAL(10,2)`（**快照**）；`create_time`。

**t_order_status_log**：`id` PK；`order_id`（`idx_log_order`）；`from_status`/`to_status` TINYINT；`operator_type VARCHAR(16)`（USER/SHOP/RIDER/SYSTEM）；`operator_id`；`time DATETIME`。

**t_payment_mock**：`id` PK；`order_no`（`idx_order_no`）；`trade_no`；`pay_amount`；`callback_time`。

**t_review**：`id` PK；`order_id`/`order_no`；`user_id`/`shop_id`/`rider_id`；`shop_score_overall/taste/pack` INT(1~5)；`rider_score_service/speed` INT(1~5)；`content`/`images`；`anonymous`；`shop_reply`/`reply_time`；`audit_status TINYINT DEFAULT 1`（1通过/2下架）；`audit_time`；`platform_reply`；`reply_by`（SHOP/PLATFORM）；`create_time`。

**t_outbox**：`id` PK；`event_type VARCHAR(64)`（= MQ routingKey）；`payload TEXT`（JSON）；`delay_minutes BIGINT DEFAULT 0`；`status TINYINT DEFAULT 0`（0待投递/1已投递/2死信）；`retry_count INT DEFAULT 0`；`create_time`；`sent_time`；**联合索引 `idx_outbox_status(status, id)`**。

### 4.4 派单域

**t_rider**：`id` PK（**注释明确 t_rider.id == t_user.id**，登录账号在 user 服务）；`name`/`phone`；`status TINYINT DEFAULT 0`（0休息/1在线/2配送中，`idx_rider_status`）；`current_lng/current_lat`；`capacity INT DEFAULT 3`（同时持单上限）；`accept_count INT DEFAULT 0`（历史接单数）；时间字段；`deleted`。

**t_dispatch_record**：`id` PK；`order_id`；`batch_no`（`idx_record_batch`）；`strategy VARCHAR(8)`（A/B/C，`idx_record_strategy`）；`rider_id`；`candidate_count INT`；`candidate_details TEXT`（候选明细 JSON）；`decision_time_ms INT`；`create_time`。

**t_batch_stat**：`id` PK；`batch_no`；`strategy`；`order_count`；`rider_count`；`total_empty_distance DOUBLE`（总空驶米数）；`dispatch_time_ms INT`；`create_time`。

**t_dispatch_config**：`id` PK；`cfg_key VARCHAR(64) NOT NULL UNIQUE`（`dispatch.strategy`/`dispatch.mode`/`dispatch.assignAfterCook`）；`cfg_value VARCHAR(255)`；时间字段。种子幂等插入 `dispatch.mode=auto`、`dispatch.assignAfterCook=false`。

### 4.5 聊天域（一单一群）

**t_chat_session**：`id` PK；`order_id`（`idx_order_group`，原 `uk_order_peer` 已删）；`peer_type VARCHAR(8) DEFAULT 'GROUP'`（群聊后降级，历史值兼容 SHOP/RIDER）；`user_id`；`peer_id`（历史字段）；`last_msg VARCHAR(512)`；`last_time`；`create_time`。

**t_chat_message**：`id` PK；`session_id`（`idx_session_time(session_id,id)`）；`sender_id BIGINT`（发送方身份 ID）；`sender_role VARCHAR(8) DEFAULT 'USER'`（013 补列，与 sender_id 共同定位防 id 撞号）；`receiver_id`（历史兼容）；`msg_type VARCHAR(8)`（TEXT/IMAGE/LOCATION/ORDER_CARD/SYSTEM）；`content TEXT`；`is_read TINYINT DEFAULT 0`（历史兼容，实体用 `@TableField("is_read")` 避开 MySQL 保留字）；`create_time`。

**t_chat_session_member**：`id` PK；`session_id`；`role VARCHAR(8)`（USER/SHOP/RIDER）；`identity_id BIGINT`（USER=userId/SHOP=shopId/RIDER=riderId）；`last_read_message_id BIGINT DEFAULT 0`（**已读游标**）；`join_time`；**唯一键 `uk_chat_member(session_id, role, identity_id)`** + `idx_chat_member_identity(role, identity_id)`。

### 4.6 秒杀域（神抢手 2.0）

**t_flash_activity**：`id` PK；`title`；`cover`（封面图）；`status TINYINT DEFAULT 0`（0草稿/1已发布/2进行中/3已结束/4已结算）；`start_time`/`end_time`；`published_by`/`open_by`；时间字段；`deleted`。

**t_flash_item**：`id` PK；`activity_id`（`idx_activity`）；`shop_id`（`idx_shop`）；`dish_id`；`dish_name`；`origin_price`/`flash_price`；`per_limit INT DEFAULT 1`；`status TINYINT DEFAULT 0`（0待审/1上架/2下架）；`audit_by`；时间字段。

**t_flash_stock**：`id` PK；`item_id`（**`uk_item` 唯一**）；`total INT`；`available INT DEFAULT 0`；`sold INT DEFAULT 0`；`version BIGINT DEFAULT 0`（**乐观锁**，代码手写 CAS 非 `@Version`）；时间字段。

**t_flash_grab_log**：`id` PK；`user_id`；`idempotent_key VARCHAR(64)`；`item_id`（`idx_item`）；`num`；`order_no`；`status TINYINT DEFAULT 0`（0受理/1成功/2失败）；`create_time`；**唯一键 `uk_user_key(user_id, idempotent_key)`**。

---

## 五、表关系（全部为**逻辑外键**，无物理 FOREIGN KEY）

| 父表 → 子表 | 关联字段 | 基数 |
|---|---|---|
| t_user → t_address | `t_address.user_id` | 1:N |
| t_user → t_shop | `t_shop.owner_user_id` | 1:N |
| t_shop → t_category / t_dish | `shop_id` | 1:N |
| t_category → t_dish | `category_id` | 1:N |
| t_user / t_shop / t_rider → t_order | `user_id` / `shop_id` / `rider_id` | 1:N |
| t_order → t_order_detail / t_order_status_log | `order_id` | 1:N |
| t_order → t_payment_mock / t_review | `order_no` / `order_id` | 1:1 |
| t_order → t_chat_session | `order_id` | 1:1（一单一群） |
| t_chat_session → t_chat_message / t_chat_session_member | `session_id` | 1:N |
| t_flash_activity → t_flash_item | `activity_id` | 1:N |
| t_dish → t_flash_item | `dish_id` | 1:N |
| t_flash_item → t_flash_stock（uk_item） / t_flash_grab_log | `item_id` | 1:1 / 1:N |
| t_flash_item → t_order | `activity_item_id` + `flash_price` | N:1（秒杀溯源） |
| t_dispatch_record ↔ t_batch_stat | `batch_no` | N:1（逻辑） |
| t_order（事件）→ t_outbox | `event_type`/`payload` | 1:N（业务事件） |
| t_order（事件）→ t_message | `biz_no`=订单号，`receiver_id`=商家账号 | 1:N |

---

## 六、索引设计汇总

### 唯一索引
| 索引 | 表(列) | 来源 |
|---|---|---|
| 列级 UNIQUE | t_user(username) | 基础 DDL |
| 列级 UNIQUE | t_order(order_no) | 基础 DDL |
| `uk_uniq_token` | t_order(uniq_token) | 004 迁移 |
| UNIQUE | t_dispatch_config(cfg_key) | 遗留脚本 |
| `uk_item` | t_flash_stock(item_id) | 011 / 015 |
| `uk_user_key` | t_flash_grab_log(user_id, idempotent_key) | 011 |
| `uk_chat_member` | t_chat_session_member(session_id, role, identity_id) | 013 |
| ~~`uk_order_peer`~~ | t_chat_session(order_id, peer_type) | 011 建、**013 删** |

### 联合索引
| 索引 | 表(列) | 用途 |
|---|---|---|
| `idx_outbox_status` | t_outbox(status, id) | Outbox 投递器扫描 |
| `idx_order_status_ctime` | t_order(status, create_time) | 按状态+时间扫描（OP-10，仅迁移文件） |
| `idx_order_group` | t_chat_session(order_id) | 一单一群后按订单查会话 |
| `idx_session_time` / `idx_msg_session_time` | t_chat_message(session_id, id) | 会话消息游标分页 |
| `idx_chat_member_identity` | t_chat_session_member(role, identity_id) | 按身份查群成员 |
| `idx_receiver_read` | t_chat_message(receiver_id, is_read) | 历史未读查询 |

### 普通单列索引（real 统一命名）
`idx_address_user`、`idx_message_receiver`、`idx_category_shop`、`idx_dish_shop`/`idx_dish_category`、`idx_order_user`/`idx_order_shop`/`idx_order_rider`/`idx_order_status`/`idx_order_created`、`idx_detail_order`、`idx_log_order`、`idx_review_shop`/`idx_review_order`、`idx_rider_status`、`idx_record_order`/`idx_record_batch`/`idx_record_strategy`、`idx_activity`/`idx_shop`、`idx_item`。

> 遗留/H2 脚本有别名（如 `idx_user_id`、`idx_shop_id`、`idx_status`），属 migration 兼容痕迹。

---

## 七、实体类与表映射

| 实体类 | 表 | @TableId | 特殊注解 |
|---|---|---|---|
| `User` | t_user | `IdType.INPUT`（雪花 ID） | role + roles 双字段；@TableLogic |
| `Address` / `Message` | t_address / t_message | AUTO | @TableLogic |
| `Shop` / `Category` / `Dish` | t_shop / t_category / t_dish | AUTO | @TableLogic |
| `Order` | t_order | AUTO | uniqToken/activityItemId/flashPrice/deliveryType；@TableLogic |
| `OrderDetail` / `OrderStatusLog` / `PaymentMock` / `Review` / `OutboxEvent` | 对应表 | AUTO | — |
| `FlashActivity/Item/Stock/GrabLog` | t_flash_* | AUTO | version 手写 CAS；idempotentKey |
| `Rider` | t_rider | AUTO | 注释 t_rider.id == t_user.id；@TableLogic |
| `DispatchRecord` / `BatchStat` / `DispatchConfig` | 对应表 | AUTO | candidateDetails String |
| `ChatSession` | t_chat_session | AUTO | peer_type 语义降级 |
| `ChatMessage` | t_chat_message | AUTO | **`@TableField("is_read")`** 避开保留字；senderRole |
| `ChatSessionMember` | t_chat_session_member | AUTO | lastReadMessageId 游标 |

> Mapper 全部为 `extends BaseMapper<T>` 空接口，**无自定义 SQL/XML**；高级查询用 `LambdaQueryWrapper`/`LambdaUpdateWrapper`；全局 `map-underscore-to-camel-case: true`。

---

## 八、特殊设计

### 8.1 订单状态机（11 个状态）
| 值 | 常量 | 含义 |
|---|---|---|
| 1 | PENDING_PAY | 待支付 |
| 2 | PENDING_ACCEPT | 待接单 |
| 3 | DISPATCHING | 派单中 |
| 4 | PENDING_PICKUP | 待取餐 |
| 5 | DELIVERING | 配送中 |
| 6 | COMPLETED | 已完成 |
| 7 | CANCELLED | 已取消 |
| 8 | REFUNDED | 已退款 |
| 9 | COOKING | 备餐中 |
| 11 | DELIVERED_CONFIRM | 已送达待确认 |

合法流转：`1→{2,7}`；`2→{3,9,8,6}`；`3→{9,4,8,6}`；`9→{4,11,8,6}`；`4→{5,8,6}`；`5→{11,8,6}`；`11→{6,8}`。`OrderStateMachine.assertCanTransit` 校验，非法抛 `BizException`；每次流转写 `t_order_status_log`。自提单走 `2→9→11→6` 不进派单池。

### 8.2 多端角色位掩码
`USER=1 / SHOP=2 / RIDER=4 / ADMIN=8`；`has(mask,target)=(mask&target)==target`；`primary()` 优先级 ADMIN>RIDER>SHOP>USER。JWT 与网关注入头均双写 `roles` + legacy `role`。`003_add_roles.sql` 的坑：新列默认必须为 **0**（非 1），否则回填 UPDATE 会把位掩码写错。

### 8.3 乐观锁（秒杀库存）
`t_flash_stock.version BIGINT DEFAULT 0`；`FlashOrderProcessor.updateSold()` 手写 CAS：
```java
.eq(FlashStock::getVersion, stock.getVersion())
.setSql("available = available - " + num + ", sold = sold + " + num + ", version = version + 1")
```
冲突（rows==0）降级为"按数量重算"直接扣减。**未用** `@Version` 注解。

### 8.4 已读游标（群聊未读）
`t_chat_session_member.last_read_message_id`：未读数 = 群内 `id > 游标` 且发送者不是自己；标记已读 = 推进游标到群内最大消息 id；历史分页用 `lt(id, cursor)`。相比"每消息×成员写 is_read"避免笛卡尔积膨胀。

### 8.5 幂等 token
- 下单：`t_order.uniq_token` + `uk_uniq_token`；Redis `idempotent:<key>` TTL 3600s 前置；捕获 `DuplicateKeyException` 返回已有订单。
- 秒杀：`t_flash_grab_log.uk_user_key` + Redis `flash:grab:` SETNX。
- Outbox：`status` 0/1/2 + `idx_outbox_status` 保证至少一次，消费端靠状态机幂等。

### 8.6 枚举型字段汇总
`t_shop.status`(0/1)、`t_dish.status`(0停售/1起售)、`sold_out`(0/1)、`t_review.audit_status`(1通过/2下架)、`t_flash_activity.status`(0~4)、`t_flash_item.status`(0~2)、`t_flash_grab_log.status`(0~2)、`t_outbox.status`(0~2)、`t_rider.status`(0/1/2)。

---

## 九、数据迁移与兼容性（历史遗留问题清单）

| # | 问题 | 影响 / 处理 |
|---|---|---|
| 1 | `mall_db_schema.sql` 的 t_user **无 `roles` 列**（基础脚本过时） | real 库必须执行 003 才有的位掩码 |
| 2 | 基础脚本**不含 flash / chat 表** | real 须额外执行 011_flash、011_chat、013、015 |
| 3 | `idx_order_status_ctime` 只在 005 迁移，且索引列 `create_time` 与代码查询列 `created_at` 不一致 | 超时扫描未命中该联合索引（实际靠 `idx_order_created`），属索引瑕疵 |
| 4 | `uk_uniq_token` 命名只在 004 迁移，基础/H2 为无名列级 UNIQUE | 异常信息键名因建库方式而异 |
| 5 | 秒杀表 1.0 遗留结构错配，缺 `cover` 列导致报名页 500 | 015 先 `_bak_20261117` 备份再 DROP 重建（**演示数据不迁移**） |
| 6 | 聊天从双人会话演进为一单一群 | 删 `uk_order_peer`、peer_type 降级 GROUP、peer_id/receiver_id/is_read 沦为历史列、新增 sender_role 与成员表；013 用 INSERT...SELECT 补成员 |
| 7 | `t_message` 只在 real 基础脚本定义，H2 user schema 无此表 | mock 下 MessageConsumer 投递会报表不存在（依赖 mock 不启用 MQ） |
| 8 | 列类型三处不一致：`candidate_details` real=TEXT/遗留=JSON/H2=CLOB；`t_category.name` real=64/遗留=32 | 迁移/双写需按目标库调整 |
| 9 | 默认值不一致：`t_dish.status` real/H2=0/遗留=1；`t_user.roles` H2=1/003=0→回填 | 按基础脚本新建菜品默认停售 |
| 10 | 索引命名双轨：统一库 `idx_xxx` vs 遗留 `idx_xxx_id` | DBA 脚本需兼容 |
| 11 | 分库 DDL 与单库 real 冲突：`mall_*.sql` 各自 `CREATE DATABASE` | 属历史产物，当前以 `mall_db_schema.sql` + 迁移为准 |
| 12 | 时间戳语义双轨：`created_at` 与 `create_time`、`deliver_at` 与 `delivered_time` 并存 | 查询/索引需注意使用哪一列 |
