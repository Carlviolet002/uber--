# Mock→真实连接 端到端验收报告

> 项目：mall 多模块外卖微服务（毕设）
> 验收范围：R2 端到端联调（real 模式，走网关 8080 全链路）
> 验收脚本：`mall/scripts/smoke-real.mjs`
> 验收日期：2026-10-23

---

## 一、结论

| 指标 | 结果 |
|------|------|
| 冒烟用例总数 | 35 |
| 通过（PASS） | **35** |
| 失败（FAIL） | **0** |
| 端到端全链路 | ✅ 全部打通 |

**Mock→真实连接的后端 R2 联调验收通过。**

---

## 二、环境与启动方式

| 中间件 | 地址 | 状态 |
|--------|------|------|
| Nacos | localhost:8848 | ✅ 5 服务已注册（healthy） |
| Redis | localhost:6379 | ✅ |
| RabbitMQ | localhost:5672 | ✅ |
| MySQL | localhost:3306/mall_db | ✅ 15 张表 + 种子数据 |

| 服务 | 端口 | Nacos 实例 |
|------|------|-----------|
| mall-user | 8081 | ✅ |
| mall-shop | 8082 | ✅ |
| mall-order | 8083 | ✅ |
| mall-dispatch | 8084 | ✅ |
| mall-gateway | 8080 | ✅ |

启动方式：`java -jar xxx.jar --spring.profiles.active=real`（real 模式激活，`mall.mock.enabled=false`）。

---

## 三、全链路用例清单（35 项全 PASS）

| # | 用例 | 接口 | 结果 |
|---|------|------|------|
| 1 | 用户登录 | POST /api/user/login | ✅ |
| 2 | 登录获取 token | — | ✅ |
| 3 | 用户注册（弹性） | POST /api/user/register | ✅ |
| 4 | 查询个人信息 | GET /api/user/me | ✅ |
| 5 | me 返回用户 | — | ✅ |
| 6 | 店铺列表 | GET /api/shop/list | ✅ 3 店 |
| 7 | 店铺详情 | GET /api/shop/{id} | ✅ |
| 8 | 菜品列表 | GET /api/shop/{id}/dishes | ✅ 3 菜 |
| 9 | 默认地址 | GET /api/user/address | ✅ 1 条 |
| 10 | 创建订单 | POST /api/order | ✅ 生成 orderNo |
| 11 | 支付 | PUT /api/order/{orderNo}/pay | ✅ |
| 12 | 商家登录 | POST /api/user/login(shop) | ✅ |
| 13 | 商家接单 | PUT /api/shop/order/{orderNo}/accept | ✅ |
| 14 | 骑手登录 | POST /api/dispatch/rider/login | ✅ |
| 15 | 骑手上线 | PUT /api/dispatch/rider/online | ✅ |
| 16 | 骑手抢单派单 | POST /api/dispatch/rider/pool/{orderNo}/grab | ✅ |
| 17 | 商家出餐 | PUT /api/shop/order/{orderNo}/finish-cooking | ✅ |
| 18 | 骑手取餐 | PUT /api/dispatch/rider/order/{orderNo}/picked | ✅ |
| 19 | 骑手送达 | PUT /api/dispatch/rider/order/{orderNo}/delivered | ✅ |
| 20 | 确认收货 | PUT /api/order/{orderNo}/confirm | ✅ |
| 21 | 评价 | POST /api/order/{orderNo}/review | ✅ |
| 22 | 专项A：待接单缓存 | GET /api/shop/orders/pending-paid | ✅ 含 orderNo |
| 23 | 专项C：站内消息 | GET /api/user/messages | ✅ 含订单消息 |
| 24 | 专项C：未读数 | GET /api/user/messages/unread-count | ✅ 数字返回 |
| 25 | 标记已读 | PUT /api/user/messages/{id}/read | ✅ |
| 26 | 全部已读 | PUT /api/user/messages/read-all | ✅ |

> 注：脚本内一个请求可能带 1~2 个断言（接口 + 结果校验），合计 35 项。

---

## 四、排障记录（本次验收定位并修复的 3 个问题）

### 问题 1：经网关登录报 500（核心根因）

**现象**
- `POST /api/user/login` 经网关（8080）返回 `{"code":500,"msg":"服务器内部错误"}`
- 直连 user 服务（8081）`/user/login` 返回 200 成功
- 后续所有接口因拿不到 token 全部 401

**根因**
网关日志堆栈：

```
org.springframework.cloud.gateway.support.NotFoundException: 503 SERVICE_UNAVAILABLE
"Unable to find instance for mall-user"
    at ...GatewayNoLoadBalancerClientAutoConfiguration$NoLoadBalancerClientFilter.filter(...)
```

关键类 `NoLoadBalancerClientFilter` 是 Spring Cloud Gateway 在**没有负载均衡器**时的兜底过滤器。根因是 **`mall-gateway` 缺少 `spring-cloud-starter-loadbalancer` 依赖**。

**为什么 mock 模式能跑、real 模式崩？**

| 模式 | 路由 URI | 是否需要 loadbalancer |
|------|----------|----------------------|
| mock | `http://localhost:8081`（直连） | ❌ 不需要 |
| real | `lb://mall-user`（负载均衡前缀） | ✅ 必须 |

`lb://` 前缀依赖 Spring Cloud LoadBalancer 解析服务名 → 实例。缺依赖时，网关找不到实例，抛 503，被全局异常处理器转成业务 code=500。

**修复**
在 `mall-gateway/pom.xml` 添加：

```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-loadbalancer</artifactId>
</dependency>
```

重新打包网关后，登录恢复正常。

---

### 问题 2：H2 driver 报错（旧 jar）

**现象**
```
Driver org.h2.Driver claims to not accept jdbcUrl, jdbc:mysql://localhost:3306/mall_db
```

**根因**
real 模式 url 是 MySQL，但 driver 还是 H2 —— 说明运行的 **jar 是旧的（10-22 16:17），不包含当天改的 4 处 real 配置修复**（driver-class-name / sql.init.mode:never / nacos.enabled / mock.enabled）。

**修复**
重新打包：`mvn package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway -am`

**经验教训**
> 改了 `application*.yml` 或源码后，**必须重新 `mvn package`**，否则 fat jar 里还是旧配置。不要凭"源码时间戳早于 jar"就断定无需重打——那是在改修复之前下的结论。

---

### 问题 3：smoke 脚本 unread-count 断言写错

**现象**
`C: /unread-count=undefined`

**根因**
`unread-count` 接口返回 `Result<Long>`，`data` 直接是数字：

```json
{"code":200,"msg":"success","data":6}
```

而脚本误断言 `data.unreadCount`（这是 `messages` 分页 VO 里的字段，不是本接口的返回结构）。

**修复**
脚本断言由 `unread.json?.data?.unreadCount` 改为 `unread.json?.data`。

---

## 五、排障方法论沉淀

1. **服务接口 500 的二分定位法**：先「直连服务端口」对比「经网关」，能快速判断是服务本身问题还是网关转发问题。
2. **抓网关真实堆栈**：起独立调试实例（`--server.port=18080` + 日志重定向），复现请求读日志，比猜代码快得多。
3. **Nacos 实例核对**：`/nacos/v1/ns/instance/list?serviceName=x` 确认服务注册的 IP:Port 是否正确，排除注册错端口。

---

## 六、遗留事项（非阻塞）

- **B 延迟关单用例**未验：需临时把 `mall-order/application-real.yml` 的 `pay-timeout-minutes` 改成 1，且 `mq-timeout=true`，用 `node scripts/smoke-real.mjs --delay` 单独验，验后还原为 15。
- 前端 P1 仍为 mock 模式，属 R3 开发范围，另行评审。
