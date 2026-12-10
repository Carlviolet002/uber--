# JMeter 压测方案（外卖微服务）

> 部署模式：**Windows 跑 JMeter 施压，WSL 跑服务**（施压端与被测端隔离）
> 目标网关：`http://localhost:8080`（real 模式，MySQL/Redis/RabbitMQ/Nacos 就绪）
> 编写日期：2026-11-19

---

## 0. 环境实测结论（已验证，照抄即可）

| 项 | 实测值 | 说明 |
|---|---|---|
| JMeter | `/f/WinData/TestTool/apache-jmeter-5.6.3` | 已在 PATH，`jmeter -v` 可启动 |
| Java | OpenJDK 21.0.4 LTS | JMeter 5.6.3 在 Java 21 下有 `sun.awt.X11` warning，**不影响压测**，可忽略 |
| WSL 发行版 | Ubuntu-20.04（WSL2），Running | 服务全部跑在这里 |
| WSL IP | `192.168.0.114` | 会变，**不要写进脚本**；用 `localhost` 即可 |
| 服务连通 | 网关 8080 + user 8081 / shop 8082 / order 8083 / dispatch 8084 / chat 8085 全部 `/actuator/health` = 200 | Windows `curl localhost:8080` 直连通（WSL2 localhost 转发） |
| 鉴权 | 登录白名单 `POST /api/user/login`，其余接口需 `Authorization: Bearer <token>` | 网关注入 `X-User-Id` 等头 |

**结论**：施压端填 `localhost:8080` 就行，不用填 WSL IP，也不用改防火墙。

---

## 1. 压测目标与场景矩阵

| 场景 | 接口 | 加压目标 | 想验证什么 |
|---|---|---|---|
| **A. 读基准** | `GET /api/shop/list` | 摸 QPS 天花板 | 网关 + shop 服务纯读吞吐基线 |
| **B. 下单链路** | `POST /api/order` | 找 DB/MQ 瓶颈 | 事务 + Outbox 投递写入能力 |
| **C. 秒杀抢单**（核心） | `POST /api/flash/grab` | 高并发正确性 | **不超卖 / 幂等 / 限购**（项目亮点） |

建议顺序：**A 摸底 → C 秒杀（重点）→ B 下单（有余力再做）**。A 用来验证脚本正确性，C 是答辩能讲的东西。

---

## 2. 前置准备清单

- [x] real 模式服务已启动（已验证 6 个端口 200）
- [ ] **测秒杀时**：需要一个处于 open 状态、有库存的活动和商品。管理端接口准备：
  - `POST /api/flash/admin/activity` Body `{"title":"压测专享","cover":"","startTime":"2026-11-19 00:00:00","endTime":"2026-11-30 00:00:00"}`
  - `POST /api/flash/admin/activity/{id}/publish` → `/open`
  - `POST /api/flash/merchant/item` Body `{"shopId":1,"activityId":<id>,"dishId":1,"flashPrice":1,"total":1000,"perLimit":1}`
  - `POST /api/flash/admin/item/{itemId}/audit?pass=true`
  - 或用管理端页面操作，效果一样。
- [ ] **调大 JMeter 堆**：编辑 `jmeter.bat`（或 `setenv.bat`），把 `HEAP` 改成 `-Xms1g -Xmx2g`。默认堆太小，高并发下施压端自己 OOM。
- [ ] **只用非 GUI 模式跑压测**，GUI 只用来编辑/调试脚本。

---

## 3. 测试计划（Test Plan）结构树

照着这个层级在 JMeter 里搭：

```
Test Plan（勾选 Run Thread Groups consecutively 顺序执行）
├── HTTP Request Defaults        # 全局：localhost / 8080 / http
├── HTTP Header Manager          # 全局：Content-Type: application/json
│
├── setUp Thread Group  [登录1次]  ← A/B 场景用：单用户
│   └── HTTP Request: POST /api/user/login
│       ├── JSON Extractor: token ← $.data.token
│       └── JSR223 PostProcessor: props.put('token', vars.get('token'))
│
├── Thread Group A [读基准]
│   ├── HTTP Header Manager: Authorization: Bearer ${__P(token)}
│   └── HTTP Request: GET /api/shop/list
│       └── 响应断言: "code":(0|200)
│
├── Thread Group B [下单]
│   ├── HTTP Header Manager: Authorization: Bearer ${__P(token)}
│   └── HTTP Request: POST /api/order  (Body 见 §5)
│       └── 响应断言 + JSON 提取 orderNo
│
├── Thread Group C [秒杀 · 多用户]
│   ├── CSV Data Set Config: users.csv (user1,user123 ...)
│   ├── Once Only Controller     # 每线程只登录一次，token 线程私有
│   │   └── HTTP: POST /api/user/login → JSON Extractor: token
│   ├── HTTP Header Manager: Authorization: Bearer ${token}
│   └── HTTP Request: POST /api/flash/grab  (Body 见 §5)
│       └── 响应断言
│
└── Summary Report + Aggregate Report + 保存结果到 result.jtl
```

**线程组顺序执行**：Test Plan 根节点勾选 *Run Thread Groups consecutively*，否则登录还没完成压测线程就发了请求，全是 401。

---

## 4. 关键元件逐步配置（照着填）

### 4.1 HTTP Request Defaults
| 字段 | 值 |
|---|---|
| Protocol | `http` |
| Server Name | `localhost` |
| Port Number | `8080` |

作用：所有 HTTP 请求不用重复填地址和端口。

### 4.2 登录取 token（两种方式，按场景选）

**方式一：setUp 线程组登录一次 → 全局属性（A/B 场景用）**

1. 加 `setUp Thread Group`，线程数 1，循环 1。
2. 加 HTTP 请求：`POST /api/user/login`，Body Data：
   ```json
   {"username":"user1","password":"user123"}
   ```
3. 加 **JSON Extractor**：
   - Names of created variables：`token`
   - JSON Path expressions：`$.data.token`
   - Match No.：`1`
4. 加 **JSR223 PostProcessor**（Language: Groovy）：
   ```groovy
   props.put('token', vars.get('token'))
   ```
5. 其他线程组的 Header Manager 用全局属性读取：`Authorization: Bearer ${__P(token)}`

> 为什么用 JSR223 而不是 BeanShell：BeanShell 在 Java 21 下易报错且慢，JSR223+Groovy 是 JMeter 官方推荐，JMeter 自带 Groovy。

**方式二：CSV 用户池 + 每线程登录（C 秒杀场景用）**

1. 建 `users.csv`，内容：
   ```
   username,password
   user1,user123
   user2,user123
   ...
   ```
   > 项目种子账号只有 `user1`，其余用户需先注册（`POST /api/user/register` 是白名单），或用同一账号多开线程（此时限购 perLimit=1 会限制单用户成功次数——这正好用来验证限购）。
2. 线程组里加 **CSV Data Set Config**：Filename 填 `users.csv`，Variable Names 填 `username,password`，Sharing mode 选 `All threads`（每个线程独占一行）。
3. 登录请求放在 **Once Only Controller** 里（每线程只登录一次），JSON 提取 `token` 到**线程私有变量**（不加 props.put）。
4. Header Manager 用 `${token}`（线程私有）。

### 4.3 HTTP Header Manager
- 全局那个只放 `Content-Type: application/json`。
- 鉴权头**放在各线程组内部**（放在 Test Plan 根节点会污染登录请求）。
- 值：`Bearer ${__P(token)}`（方式一）或 `Bearer ${token}`（方式二）。

### 4.4 断言
在 HTTP 请求下加 **Response Assertion**：
- Field to Test：`Text Response`
- Pattern Matching Rules：`Contains`
- Patterns to Test：`"code":0`（项目成功返回 code=0 或 200；若担心 200 的情况，填正则 `(?s)"code":(0|200)` 并勾选 Regex）

勾选 **Ignore Status** 会让断言在 HTTP 非 2xx 时也只按内容判断——按需。

### 4.5 线程组与梯度加压（核心技巧）

线程组的线程数用属性参数化，这样**一条脚本用命令行切换并发**，不用改 GUI：

| 字段 | 值 |
|---|---|
| Number of Threads | `${__P(threads,10)}` |
| Ramp-up Period (seconds) | `${__P(ramp,10)}` |
| Loop Count | 勾选 Forever，配合 Scheduler Duration `${__P(duration,30)}` |

然后外部用循环调用不同并发（见 §6），实现梯度加压。

### 4.6 监听器
压测时**只保留轻量监听器**，别开 View Results Tree（记录树会疯狂写内存/磁盘，拖垮施压端）：
- `Summary Report`
- `Aggregate Report`（看 95%/99% Line 的关键）
- 结果写文件：命令行 `-l result.jtl`

需要曲线图（TPS/响应时间随时间）再装插件 `jpgc-graphs`，非必需。

---

## 5. 三个场景的请求配置

| 场景 | Method | Path | Body / 参数 | 关键断言 |
|---|---|---|---|---|
| 登录 | POST | `/api/user/login` | `{"username":"user1","password":"user123"}` | `$.data.token` 非空 |
| A 读基准 | GET | `/api/shop/list` | 无（可加 `?lng=116.4&lat=39.9`） | `"code":0` |
| B 下单 | POST | `/api/order` | 见下方 | 返回含 `orderNo` |
| C 秒杀 | POST | `/api/flash/grab` | 见下方 | `"code":0` 或库存相关提示 |

**B 下单 Body**（shopId/addressId/dishId 可用 GET `/api/user/address`、`/api/shop/list`、`/api/shop/{id}/dishes` 先查出来填死，演示够用）：
```json
{
  "shopId": 1,
  "addressId": 1,
  "items": [{"dishId": 1, "num": 1}],
  "idempotentKey": "bench_order_${__threadNum}_${__counter(,)}"
}
```

**C 秒杀 Body**：
```json
{
  "activityItemId": 1,
  "num": 1,
  "idempotentKey": "bench_flash_${__UUID()}"
}
```
`${__UUID()}` 保证每请求幂等 key 唯一（否则幂等机制会把重复请求挡掉，压不出量）。

> ⚠️ 重要事实：项目里定义了 `rateLimitUser=5/s`、`rateLimitGlobal=200/s`，但**全仓无任何代码引用，网关也没配比额限流**——即**实际没有后端限流**。别指望令牌桶兜底，超卖全靠 Redis+Lua 原子扣减顶着，这恰好是压测要验证的。

---

## 6. 执行方式

### 单档压测
```bash
cd /f/WinData/TestTool/apache-jmeter-5.6.3/bin
./jmeter -n -t /f/WinData/毕设qoder/mall/scripts/bench.jmx \
  -Jthreads=100 -Jramp=10 -Jduration=30 \
  -l /f/WinData/毕设qoder/mall/scripts/result.jtl \
  -e -o /f/WinData/毕设qoder/mall/scripts/report/
```
参数：`-n` 非 GUI / `-t` 脚本 / `-Jxxx` 传脚本里 `${__P(xxx)}` 的属性 / `-l` 结果文件 / `-e -o` 生成 HTML 报告。

### 梯度加压（推荐，找拐点）
```bash
for t in 10 50 100 200 500; do
  echo "===== 并发 $t 开始 ====="
  ./jmeter -n -t bench.jmx -Jthreads=$t -Jramp=10 -Jduration=30 \
    -l "result_$t.jtl" -e -o "report_$t/"
  echo "===== 并发 $t 结束 ====="
done
```
每档 30 秒，逐档加压。当**并发增加但 QPS 不再上升、P99 陡增、错误率抬头**时，就是容量拐点。

> 注意：秒杀场景重复压测会把库存打空，每轮前用管理端 `POST /api/flash/admin/reconcile` 校准库存，或重建活动/商品。

---

## 7. 结果解读

### 看哪些指标（Aggregate Report）

| 指标 | 含义 | 判断 |
|---|---|---|
| Samples | 总请求数 | — |
| Average / Median | 平均/中位响应时间 | 看趋势 |
| **95% / 99% Line** | 95%/99% 请求的最慢耗时 | 长尾问题关键指标，面试爱问 |
| **Throughput** | QPS/TPS | 核心容量指标 |
| **Error %** | 错误率 | 超过 1% 就要查 |

### 判断数据是否有效（很重要）

压测时同时看两台机器的资源：
- **Windows 任务管理器**看 JMeter 进程 CPU：如果 JMeter 先到 100%，而 WSL 服务 CPU 还闲着 → **瓶颈在施压端，本次数据无效**，要降并发或加施压机。
- **WSL 里**看服务 CPU / GC / MySQL 慢查询 / Redis：这里到顶才是真实的服务端瓶颈。

### 瓶颈定位顺序（从外到内）
压测机自身 → 网关 → Tomcat 线程池 → DB 连接池/慢 SQL → Redis → JVM GC。

---

## 8. 秒杀场景正确性验证（答辩亮点）

光压 QPS 不够，秒杀要证明**并发正确性**：

1. **不超卖**：压前记录初始库存 total，压后调 `GET /api/flash/items?activityId=<id>` 看剩余库存，核对 `成功请求数 == total - 剩余`。Redis+Lua 的原子扣减应保证绝不超卖。
2. **幂等**：单独跑一组，对**同一个 idempotentKey** 连发 N 次，断言只有 1 次成功（`FlashGrabService` 用 `flash:grab:{userId}:{key}` 的 setIfAbsent + DB 唯一键双保险）。
3. **限购**：`perLimit=1` 时，同一用户抢 2 次应只有 1 次成功（Lua 脚本 `flash:bought:{itemId}:{userId}` 计数判断）。

把这三条的结论和截图写进论文/答辩 PPT，比单纯贴一个 QPS 数字有说服力得多。

---

## 9. 踩坑清单

| 坑 | 现象 | 解决 |
|---|---|---|
| Java 21 兼容 | `WARNING: package sun.awt.X11` | 只是 warning，能启动，忽略；追求极致稳定可换 Java 17 |
| GUI 模式压测 | 数据偏低、界面卡死 | 必须 `-n` 非 GUI |
| 堆太小 | 高并发下 JMeter OOM / GC 停顿 | `jmeter.bat` 里 HEAP 改 `-Xms1g -Xmx2g` |
| BeanShell 报错 | Java 21 下脚本失败 | 用 JSR223 + Groovy |
| 开 View Results Tree | 施压端先卡死 | 压测时禁用，用 Summary/Aggregate Report |
| 线程组并行 | 压测请求先于登录发出，全 401 | Test Plan 勾选 *Run Thread Groups consecutively* |
| token 放全局头 | 登录请求也带 token，被网关拦 | Header Manager 放线程组内，不放根节点 |
| WSL IP 写死 | WSL 重启后连不上 | 用 `localhost:8080` |
| 秒杀库存打空 | 第二轮全是库存不足 | 每轮前 reconcile 校准或重建商品 |
| idempotentKey 重复 | 幂等机制挡掉请求，压不出量 | 用 `${__UUID()}` 或 `${__counter(,)}` |

---

## 10. 压测报告记录模板（每档填一份）

```
场景：________   并发数：____   Ramp-up：____s   时长：____s
环境：Win JMeter 5.6.3 / Java21  →  WSL Ubuntu20.04  real 模式
---------------------------------------------------------------
Samples: ______   QPS(Throughput): ______   Error%: ______
Average: ____ms   Median: ____ms   95% Line: ____ms   99% Line: ____ms
JMeter CPU 峰值: ____%   WSL 服务 CPU 峰值: ____%
---------------------------------------------------------------
瓶颈判断：___________________________________________
秒杀正确性（如适用）：不超卖 □  幂等 □  限购 □
```

---

## 附：最小可用路径（想立刻开跑）

1. GUI 打开 JMeter，照 §3 建一个只含「HTTP Request Defaults + setUp 登录 + Thread Group A（GET /api/shop/list）+ Aggregate Report」的计划，存为 `mall/scripts/bench.jmx`。
2. 命令行跑：
   ```bash
   cd /f/WinData/TestTool/apache-jmeter-5.6.3/bin
   ./jmeter -n -t /f/WinData/毕设qoder/mall/scripts/bench.jmx \
     -Jthreads=50 -Jramp=10 -Jduration=30 \
     -l /f/WinData/毕设qoder/mall/scripts/result.jtl \
     -e -o /f/WinData/毕设qoder/mall/scripts/report/
   ```
3. 打开 `report/index.html` 看报告。跑通后按 §4~§5 加 B/C 场景和梯度加压。
