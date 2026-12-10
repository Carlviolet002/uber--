# mall 外卖平台 — 接口文档（API 文档）

> 项目：`F:\WinData\毕设qoder\mall` ｜ 基于全部 16 个 Controller、Result/ResultCode、网关配置与 3 套 WebSocket 处理器源码实际核实。
> 前端调用统一以 `/api/...` 开头，经网关 `StripPrefix=1` 剥掉 `/api` 后转发到各服务。

---

## 一、接口总览与约定

### 1.1 Controller 清单

| 模块 | Controller | 类级路径 | 职责 |
|---|---|---|---|
| user | `UserController` | `/user` | 注册登录、个人信息、地址管理、用户分页 |
| user | `MessageController` | `/user/messages` | 站内消息（**仅 real**） |
| user | `InternalUserController` | `/internal/user` | 内部：按 id 查地址 |
| shop | `ShopController` | `/shop` | 商家/菜品/分类、营业状态、订单代理 |
| shop | `PaidOrderController` | `/shop/orders` | 已支付待接单订单号（**仅 real**） |
| shop | `InternalShopController` | `/internal/shop` | 内部：商家详情、菜品查询 |
| order | `OrderController` | `/order` | 用户侧订单：下单/支付/列表/详情/取消/催单/确认/评价 |
| order | `AdminOrderController` | `/order/admin` | 管理端：看板、评价审核/回复（全 ADMIN） |
| order | `InternalOrderController` | `/internal/order` | 内部：15 个服务间接口 |
| order | `FlashController` | `/flash` | 神抢手用户端 |
| order | `FlashAdminController` | `/flash/admin` | 神抢手管理端（全 ADMIN） |
| order | `FlashMerchantController` | `/flash/merchant` | 神抢手商家端（全 SHOP） |
| dispatch | `AdminController` | `/dispatch/admin` | 管理端：派单记录/批次/策略/配置/骑手（全 ADMIN） |
| dispatch | `RiderController` | `/dispatch/rider` | 骑手端：登录/上下线/位置/抢单/状态流转 |
| dispatch | `SimCompareController` | `/dispatch/admin` | 管理端：A/B/C 策略仿真对比（全 ADMIN） |
| chat | `ChatController` | 无类级路径（方法写全路径） | 一单一群 REST 管理 + 内部入群 |

### 1.2 统一响应格式

```json
{ "code": 200, "msg": "success", "data": { ... } }
```

| code | 含义 | 典型场景 |
|---|---|---|
| 200 | 成功 | 所有 `Result.ok()` |
| 400 | 参数校验失败 | `@Validated`/`@Valid` 校验失败 |
| 401 | 未登录/Token 过期 | 网关 401；`requireUserId()` 缺头 |
| 403 | 无权限 | `checkAdmin`/`checkShop`/`checkRider`/`requireUser` 等 |
| 404 | 资源不存在 | 枚举已定义，controller 未见直接使用 |
| 500 | 服务器内部错误 | 全局异常兜底；`Result.fail(msg)` 默认 |

异常映射（`GlobalExceptionHandler`，`@RestControllerAdvice`）：`BizException`→业务 code + 自定义 msg；`MethodArgumentNotValidException`→400 + 首个字段错误；其他 `Exception`→500 + "服务器内部错误"。

### 1.3 鉴权规则

- **网关白名单（直接放行）**：`/api/user/login`、`/api/user/register`、`/api/dispatch/rider/login`、`/actuator/**`、`/ws/**`。
- 其余请求须带 `Authorization: Bearer <token>`，网关解析后注入 `X-User-Id` / `X-User-Role`（legacy） / `X-User-Roles`（位掩码十进制）。
- 角色位掩码：`USER=1 / SHOP=2 / RIDER=4 / ADMIN=8`，一位用户可多角色。
- 网关 401 响应：`{"code":401,"msg":"未登录或Token已过期","data":null}`。
- `/internal/**` 内部接口无鉴权（服务直连，网络层隔离）。

> 注意：`FlashAdminController` 的 `X-User-Roles` 默认 8、`FlashMerchantController` 默认 2、`OrderController` 部分接口默认 1 —— 缺头时按默认值兜底（便于联调），实际部署需注意。

---

## 二、用户服务（mall-user，经 `/api/user/**`）

### 2.1 UserController（`/user`）

| 方法 | 路径 | 功能 | 请求参数 | 身份头 | 返回 |
|---|---|---|---|---|---|
| POST | `/user/register` | 注册（白名单） | `@Validated @RequestBody RegisterDTO` | 无 | `Result<Void>` |
| POST | `/user/login` | 登录（白名单） | `@Validated @RequestBody LoginDTO` | 无 | `Result<LoginResult>` |
| GET | `/user/me` | 个人信息 | — | X-User-Id(可选) | `Result<UserVO>` |
| PUT | `/user/me` | 修改个人信息 | `@RequestBody UpdateMeDTO` | X-User-Id(可选) | `Result<UserVO>` |
| GET | `/user/list` | 用户分页（**仅 ADMIN**） | `page=1`, `pageSize=10` | X-User-Roles | `Result<Page<UserVO>>` |
| POST | `/user/address` | 新增地址 | `@Validated @RequestBody AddressDTO` | X-User-Id | `Result<AddressVO>` |
| GET | `/user/address` | 地址列表 | — | X-User-Id | `Result<List<AddressVO>>` |
| PUT | `/user/address/{id}` | 修改地址 | `@PathVariable Long id` + AddressDTO | X-User-Id | `Result<AddressVO>` |
| DELETE | `/user/address/{id}` | 删除地址 | `@PathVariable Long id` | X-User-Id | `Result<Void>` |

### 2.2 MessageController（`/user/messages`，仅 real 模式）

| 方法 | 路径 | 功能 | 参数 | 身份头 | 返回 |
|---|---|---|---|---|---|
| GET | `/user/messages` | 分页列表 + 未读数 | `page=1`, `pageSize=20` | X-User-Id(必填) | `Result<MessagePageVO>` |
| GET | `/user/messages/unread-count` | 未读数（角标） | — | X-User-Id | `Result<Long>` |
| PUT | `/user/messages/{id}/read` | 标记已读 | `@PathVariable Long id` | X-User-Id | `Result<Void>` |
| PUT | `/user/messages/read-all` | 全部已读 | — | X-User-Id | `Result<Void>` |

### 2.3 内部接口（`/internal/user`）

| 方法 | 路径 | 功能 | 调用方 |
|---|---|---|---|
| GET | `/internal/user/address/{id}` | 按 id 查地址（不校验归属） | mall-order |

---

## 三、商家服务（mall-shop，经 `/api/shop/**`）

### 3.1 ShopController（`/shop`）

| 方法 | 路径 | 功能 | 参数 | 身份头 | 角色 | 返回 |
|---|---|---|---|---|---|---|
| GET | `/shop/list` | 商家列表（可传经纬度排序） | `lng`, `lat`（可选） | 无 | 无 | `Result<List<ShopVO>>` |
| GET | `/shop/{id}` | 商家详情 | `@PathVariable Long id` | 无 | 无 | `Result<ShopVO>` |
| GET | `/shop/mine` | 我的店铺（懒建档） | — | X-User-Id | 无 | `Result<ShopVO>` |
| GET | `/shop/{id}/dishes` | 菜品列表 | `@PathVariable Long id` | 无 | 无 | `Result<List<DishVO>>` |
| GET | `/shop/{id}/categories` | 分类列表 | `@PathVariable Long id` | 无 | 无 | `Result<List<CategoryVO>>` |
| PUT | `/shop/{id}/status` | 修改营业状态 | id + ShopStatusDTO | 无 | 无本地校验 | `Result<Void>` |
| POST | `/shop/dish` | 新增菜品 | DishDTO | 无 | 无本地校验 | `Result<DishVO>` |
| PUT | `/shop/dish/{id}` | 修改菜品 | id + DishDTO | 无 | 无本地校验 | `Result<DishVO>` |
| DELETE | `/shop/dish/{id}` | 删除菜品 | id | 无 | 无本地校验 | `Result<Void>` |
| PUT | `/shop/dish/{id}/sold-out` | 切换沽清 | id + `soldOut` boolean | X-User-Id/Roles | **checkShop** | `Result<DishVO>` |
| PUT | `/shop/order/{orderNo}/accept` | 商家接单（代理） | orderNo | 无 | 无本地校验 | `Result<Void>` |
| PUT | `/shop/order/{orderNo}/reject` | 商家拒单（代理） | orderNo + RejectDTO(可选) | 无 | 无本地校验 | `Result<Void>` |
| PUT | `/shop/order/{orderNo}/finish-cooking` | 出餐完成 | orderNo | X-User-Roles | **checkShop** | `Result<Void>` |
| GET | `/shop/orders` | 商家订单列表 | `shopId`, `status`, `page`, `pageSize` | X-User-Id/Roles | **checkShop** | `Result<Object>` |
| GET | `/shop/{shopId}/reviews` | 商家评价列表 | shopId | 无 | 无 | `Result<Object>` |
| PUT | `/shop/review/{id}/reply` | 商家回复评价 | id + ReplyDTO | X-User-Id/Roles | **checkShop** | `Result<Void>` |

> 源码事实：`/shop/{id}/status`、dish 增删改、接单/拒单**只有注释写 SHOP/ADMIN，方法体内无角色校验**（依赖网关鉴权 + 下游兜底）；真正执行 `checkShop()` 的只有 soldOut、finishCooking、orders、replyReview 四处。

### 3.2 PaidOrderController（`/shop/orders`，仅 real）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| GET | `/shop/orders/pending-paid` | 查已支付待接单订单号（Redis `shop:paid:{shopId}`） | `shopId` | `Result<List<String>>` |

### 3.3 内部接口（`/internal/shop`）

| 方法 | 路径 | 功能 | 调用方 |
|---|---|---|---|
| GET | `/internal/shop/{id}` | 商家详情 | mall-order |
| GET | `/internal/shop/{shopId}/dishes?dishIds=1,2,3` | 按 id 列表查起售菜品 | mall-order |

---

## 四、订单服务（mall-order，经 `/api/order/**`、`/api/flash/**`）

### 4.1 OrderController（`/order`）

| 方法 | 路径 | 功能 | 参数 | 身份头 | 返回 |
|---|---|---|---|---|---|
| POST | `/order` | 创建订单 | `@Valid CreateOrderDTO` | X-User-Id | `Result<Map<String,Object>>` |
| PUT | `/order/{orderNo}/pay` | 模拟支付 | orderNo | X-User-Id/Roles | `Result<Void>` |
| GET | `/order/list` | 订单列表 | `status`, `urgeFlag`, `page`, `pageSize` | X-User-Id/Roles | `Result<Page<OrderVO>>` |
| GET | `/order/{orderNo}` | 订单详情 | orderNo | X-User-Id/Roles | `Result<OrderDetailVO>` |
| PUT | `/order/{orderNo}/cancel` | 取消订单 | orderNo + CancelDTO(可选) | X-User-Id/Roles | `Result<Void>` |
| POST | `/order/{orderNo}/urge` | 催单 | orderNo | X-User-Id | `Result<Void>` |
| PUT | `/order/{orderNo}/confirm` | 确认收货 | orderNo | X-User-Id | `Result<Void>` |
| POST | `/order/{orderNo}/review` | 提交评价 | orderNo + `@Valid ReviewDTO` | X-User-Id | `Result<Long>` |
| GET | `/order/{orderNo}/review` | 查询自己对订单的评价 | orderNo | X-User-Id | `Result<ReviewVO>` |

### 4.2 AdminOrderController（`/order/admin`，全 ADMIN）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| GET | `/order/admin/stats` | 看板：GMV/订单数/已支付/送达率/超时率 | — | `Result<Map<String,Object>>` |
| GET | `/order/admin/reviews` | 跨店评价分页 | `shopId`, `keyword`, `page`, `pageSize` | `Result<Page<ReviewVO>>` |
| PUT | `/order/admin/review/{id}/audit` | 审核评价（1通过/2下架） | id + `{auditStatus}` | `Result<Void>` |
| PUT | `/order/admin/review/{id}/reply` | 平台回复评价 | id + `{content}` | `Result<Void>` |

每个方法首行 `checkAdmin(roles)`，非 ADMIN 抛 `BizException(403,"无权限")`。

### 4.3 FlashController（`/flash`，用户端）

| 方法 | 路径 | 功能 | 参数 | 身份头 | 返回 |
|---|---|---|---|---|---|
| GET | `/flash/activities` | 进行中活动列表 | — | X-User-Roles | `Result<List<FlashActivityDTO>>` |
| GET | `/flash/items` | 活动菜品项（含实时库存） | `activityId` | X-User-Roles | `Result<List<FlashItemDTO>>` |
| POST | `/flash/grab` | 抢购核心快路径 | `@Valid GrabRequest` | X-User-Id/Roles | `Result<GrabResult>` |
| GET | `/flash/grab/result` | 抢购结果查询（WS 降级轮询） | `idempotentKey` | X-User-Id/Roles | `Result<FlashOrderResult>` |

### 4.4 FlashAdminController（`/flash/admin`，全 ADMIN）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| POST | `/flash/admin/activity` | 创建活动 | FlashActivityDTO | `Result<Long>` |
| POST | `/flash/admin/activity/{id}/publish` | 发布活动 | id | `Result<Void>` |
| POST | `/flash/admin/activity/{id}/open` | 开启活动 | id | `Result<Void>` |
| POST | `/flash/admin/activity/{id}/close` | 关闭活动 | id | `Result<Void>` |
| POST | `/flash/admin/activity/{id}/settle` | 结算活动 | id | `Result<Void>` |
| GET | `/flash/admin/activities` | 活动列表（全量） | — | `Result<List<FlashActivityDTO>>` |
| GET | `/flash/admin/activity/{id}/items` | 活动报名项（管理端） | id | `Result<List<FlashItemDTO>>` |
| POST | `/flash/admin/item/{itemId}/audit` | 审核报名项 | itemId + `pass` | `Result<Void>` |
| POST | `/flash/admin/reconcile` | 手动触发对账 | — | `Result<Void>` |

### 4.5 FlashMerchantController（`/flash/merchant`，全 SHOP）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| POST | `/flash/merchant/item` | 报名（选菜+优惠+库存，服务端校验菜品归属防越权） | FlashItemSignupDTO | `Result<Long>` |
| GET | `/flash/merchant/items` | 我的报名项 | `shopId` | `Result<List<FlashItemDTO>>` |
| GET | `/flash/merchant/activities` | 可报名活动列表 | — | `Result<List<FlashActivityDTO>>` |
| POST | `/flash/merchant/item/update` | 改库存/优惠（活动未开启前） | FlashItemSignupDTO | `Result<Void>` |

### 4.6 内部接口（`/internal/order`，15 个，服务间直连）

| 方法 | 路径 | 功能 | 调用方 |
|---|---|---|---|
| GET | `/internal/order/pending?afterCook=` | 待派订单列表 | dispatch |
| PUT | `/internal/order/{orderNo}/assign` | 派单 | dispatch |
| PUT | `/internal/order/{orderNo}/rider-accept` | 骑手确认接单 | dispatch |
| PUT | `/internal/order/{orderNo}/picked` | 骑手取餐 | dispatch |
| PUT | `/internal/order/{orderNo}/delivered` | 骑手送达 | dispatch |
| GET | `/internal/order/{orderNo}/status` | 订单状态查询 | dispatch |
| GET | `/internal/order/by-rider?riderId&status&page&pageSize` | 骑手订单列表 | dispatch |
| PUT | `/internal/order/{orderNo}/shop-accept` | 商家接单 | shop |
| PUT | `/internal/order/{orderNo}/shop-reject` | 商家拒单（body `reason`） | shop |
| PUT | `/internal/order/{orderNo}/finish-cooking` | 出餐完成 | shop |
| GET | `/internal/order/by-shop?shopId&status&page&pageSize` | 商家订单列表 | shop |
| GET | `/internal/order/reviews?shopId` | 店铺评价列表 | shop |
| PUT | `/internal/order/review/{id}/reply?shopId` | 商家回复评价 | shop |
| GET | `/internal/order/{orderNo}/participants` | 订单参与者（聊天归属校验） | chat |
| GET | `/internal/order/id/{orderId}/participants` | 按订单主键查参与者（标题用） | chat |

---

## 五、派单服务（mall-dispatch，经 `/api/dispatch/**`）

### 5.1 AdminController（`/dispatch/admin`，全 ADMIN）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| GET | `/dispatch/admin/records` | 派单记录分页 | `strategy`, `page`, `pageSize` | `Result<Page<DispatchRecord>>` |
| GET | `/dispatch/admin/batches` | 批次统计分页 | `page`, `pageSize` | `Result<Page<BatchStat>>` |
| POST | `/dispatch/admin/trigger` | 手动触发一次批次派单 | — | `Result<Map<String,Object>>` |
| GET | `/dispatch/admin/config` | 当前策略 | — | `Result<Map<String,Object>>` |
| GET | `/dispatch/admin/config/all` | 全部配置项 | — | `Result<Map<String,String>>` |
| GET | `/dispatch/admin/pool` | 抢单池（无骑手视角） | — | `Result<List<PoolOrderVO>>` |
| PUT | `/dispatch/admin/config` | 切换策略 | `{strategy}` | `Result<Void>` |
| PUT | `/dispatch/admin/config/item` | 通用配置写入（白名单 mode/assignAfterCook） | `{key,value}` | `Result<Void>` |
| GET | `/dispatch/admin/riders` | 骑手分页 | `page`, `pageSize` | `Result<Page<Rider>>` |
| POST | `/dispatch/admin/rider` | 新增骑手 | `{name,phone,capacity}` | `Result<Rider>` |

### 5.2 RiderController（`/dispatch/rider`）

| 方法 | 路径 | 功能 | 参数 | 身份头 | 校验 | 返回 |
|---|---|---|---|---|---|---|
| POST | `/dispatch/rider/login` | 骑手登录（白名单） | `{username,password}` | 无 | 非骑手 403 | `Result<LoginResult>` |
| PUT | `/dispatch/rider/online` | 上线 | — | X-User-Id | 无 | `Result<Void>` |
| PUT | `/dispatch/rider/offline` | 下线 | — | X-User-Id | 无 | `Result<Void>` |
| POST | `/dispatch/rider/location` | 位置上报 | `{lng,lat}` | X-User-Id | 无 | `Result<Void>` |
| GET | `/dispatch/rider/orders` | 骑手订单列表（默认状态 4/5） | `page`, `pageSize` | X-User-Id | 无 | `Result<List<Object>>` |
| GET | `/dispatch/rider/pool` | 抢单池（须在线） | — | X-User-Id/Roles | checkRider | `Result<List<PoolOrderVO>>` |
| POST | `/dispatch/rider/pool/{orderNo}/grab` | 抢单 | orderNo | X-User-Id/Roles | checkRider+在线 | `Result<Void>` |
| GET | `/dispatch/rider/recommend` | 推荐单（顺路 Top5） | — | X-User-Id/Roles | checkRider+在线 | `Result<RecommendVO>` |
| GET | `/dispatch/rider/status` | 在线状态回显 | — | X-User-Id | 无 | `Result<Map<String,Object>>` |
| GET | `/dispatch/rider/position/{riderId}` | 查骑手位置（登录用户） | riderId | 无 | 无 | `Result<Map<String,Object>>` |
| PUT | `/dispatch/rider/order/{orderNo}/accept` | 确认接单 | orderNo | X-User-Id | checkOwner | `Result<Void>` |
| PUT | `/dispatch/rider/order/{orderNo}/picked` | 已取餐 | orderNo | X-User-Id | checkOwner | `Result<Void>` |
| PUT | `/dispatch/rider/order/{orderNo}/delivered` | 已送达 | orderNo | X-User-Id | checkOwner | `Result<Void>` |

### 5.3 SimCompareController（`/dispatch/admin`，全 ADMIN）

| 方法 | 路径 | 功能 | 返回 |
|---|---|---|---|
| GET | `/dispatch/admin/sim-compare` | 读 `sim-result.csv`，返回 A/B/C 策略指标对比 | `Result<Map<String,Object>>` |

CSV 未生成时返回 `empty=true` + 提示"请先运行 mall-sim"。

---

## 六、聊天服务（mall-chat，经 `/api/chat/**`）

### 6.1 ChatController（方法写全路径，身份从 Header `X-User-Id` 读取）

| 方法 | 路径 | 功能 | 参数 | 返回 |
|---|---|---|---|---|
| POST | `/chat/session/ensure` | 解析/创建订单群并加入（带参与者权限校验） | `{orderNo,peerType,role,peerId}` | `Result<SessionVO>` |
| GET | `/chat/sessions` | 我的群列表（含未读） | `role`, `peerId`(可选) | `Result<List<SessionVO>>` |
| GET | `/chat/session/{sessionId}/info` | 会话详情（标题用：订单号+店铺名） | sessionId, `role`, `peerId` | `Result<Map<String,Object>>` |
| GET | `/chat/session/{sessionId}/messages` | 群历史消息（cursor 之前 limit 条） | sessionId, `cursor`(可选), `limit=30`, `role`, `peerId` | `Result<List<ChatMessageVO>>` |
| POST | `/chat/session/{sessionId}/read-all` | 进群批量标记已读 | sessionId, `role`, `peerId` | `Result<Void>` |
| GET | `/chat/unread` | 我的总未读 | `role`, `peerId` | `Result<Integer>` |

> 身份语义：**USER=userId；SHOP/RIDER=peerId（shopId/riderId），非 userId** —— 传错 peerId 会导致 read-all 静默不更新。
> 会话详情/历史/已读均调 `requireMember()`，非群成员抛"无权访问该群聊"。

### 6.2 内部接口

| 方法 | 路径 | 功能 | 调用方 |
|---|---|---|---|
| POST | `/internal/chat/group/join` | 骑手接单后自动入群（body `{orderNo,role,identityId}`） | mall-order |

---

## 七、WebSocket 端点

**关键：只有 `/ws/chat` 是 STOMP；`/ws/order` 与 `/ws/flash` 是原生 WebSocket（TextWebSocketHandler），无 `/app`、`/topic` 概念。** 网关对 `/ws/**` 全放行、不注入头，token 走查询参数自解析。

### 7.1 `/ws/chat`（STOMP，mall-chat:8085）

- **连接**：`ws://host/ws/chat?token=xxx&role=USER|SHOP|RIDER&peerId=xxx`
  - 握手 `ChatHandshakeInterceptor` 解析 JWT → userId，role/peerId 存 attributes；CONNECT 阶段封装 `ChatPrincipal`（identity：USER=userId，其他=peerId）。
- **发送目的地**：`/app/chat/send`
  - 消息体 `ChatSendDTO`：`{sessionId, msgType(TEXT|IMAGE|LOCATION|ORDER_CARD), content}`
  - 流程：校验群成员 → 落库 → 更新会话预览 → 广播。
- **订阅目的地**：`/topic/session/{sessionId}`（广播 `ChatMessageVO`：`{id,sessionId,senderId,senderRole,msgType,content,read,createTime}`）。
- **错误订阅**：`/user/queue/errors`（`@SendToUser("/queue/errors")`，收到 `Result.fail(msg)`）。
- 前端 mock 模式关闭 WS 避免无限重连。

### 7.2 `/ws/order`（原生 WS，mall-order:8083）

- **连接**：`/ws/order?token=xxx`（解析失败以 POLICY_VIOLATION 关闭）。
- 无客户端发送目的地，服务端单向推送。
- **推送格式**：`{"type":"ORDER_STATUS","orderNo":"...","status":4,"statusName":"待取餐","time":"..."}`。
- real 模式 `RiderAssignedConsumer` 推送给骑手（其次下单用户）。

### 7.3 `/ws/flash`（原生 WS，mall-order:8083）

- **连接**：`/ws/flash?token=xxx`。
- **客户端订阅**：发送 `{"type":"sub","itemId":123}`（服务端维护 `ITEM_SUBS: itemId → Set<session>`）。
- **推送格式**：
  - 抢购结果 `{status:"success|fail", itemId, userId, orderNo, message}`（real 经 `flash:pub:result:{userId}` 跨实例）。
  - 库存变化 `{itemId, stock}`（real 经 `flash:pub:stock:{itemId}`）。

### 7.4 端点对照

| 端点 | 协议 | 服务 | 连接参数 | 客户端发送 | 推送目的地/格式 |
|---|---|---|---|---|---|
| `/ws/chat` | STOMP | chat | token,role,peerId | `/app/chat/send` | `/topic/session/{id}` → ChatMessageVO |
| `/ws/order` | 原生 WS | order | token | 无 | 按 userId 推 ORDER_STATUS |
| `/ws/flash` | 原生 WS | order | token | `{"type":"sub","itemId"}` | 按 userId 推结果 / 按 itemId 推库存 |

---

## 八、网关路由映射速查

| 前端调用 | 服务 | 后端路径 |
|---|---|---|
| `/api/user/**` | user:8081 | `/user/**` |
| `/api/shop/**` | shop:8082 | `/shop/**` |
| `/api/order/**` | order:8083 | `/order/**` |
| `/api/flash/**` | order:8083 | `/flash/**` |
| `/api/dispatch/**` | dispatch:8084 | `/dispatch/**` |
| `/api/chat/**` | chat:8085 | `/chat/**` |
| `/ws/chat**` | chat:8085 | 原样转发 |
| `/ws/**` | order:8083 | 原样转发（order/flash WS） |

---

## 九、注意事项

1. 三个 Admin/SimCompare 的 403 是 **controller 内位掩码校验**，非 Spring Security。
2. `MessageController`、`PaidOrderController` 带 `@ConditionalOnProperty(mall.mock.enabled=false)`，**mock 模式无此接口**。
3. `ChatController` 未登录用 `new BizException("未登录")`（code 默认 500），与 user 模块的 401 语义不一致。
4. Flash 系列 `X-User-Roles` 有默认值兜底（Admin=8/Shop=2/User=1），缺头时按默认角色处理，联调需注意。
5. `/internal/**` 不经网关、无鉴权，由服务名直连；内部直连路径**别带 `/api`**（StripPrefix 才需要）。
