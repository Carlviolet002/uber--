# 单独启动各服务与 Nacos 操作文档（real 模式）

> 生成：2026-11-13 11:27 ｜ 适用：`F:\WinData\毕设qoder\mall`
> **定位**：手动**一个一个**单独开启 Nacos 与 6 个服务，不依赖 `start-real.cmd` 一键脚本。适合调试单个服务、只起部分服务、排查启动问题。
> **本文档只是操作说明，我没有执行任何一条启动命令**（交互红线：运行态需你确认）。

---

## 0. 一页速查

| 顺序 | 组件 | 端口 | Nacos 注册名 | 单独启动命令（各开一个 CMD 窗口） |
|---|---|---|---|---|
| 0 | Nacos | 8848 | — | `cd /d C:\nacos\bin && startup.cmd -m standalone` |
| 1 | mall-user | 8081 | `mall-user` | `cd /d %ROOT%\mall-user && mvn spring-boot:run -Dspring-boot.run.profiles=real` |
| 2 | mall-shop | 8082 | `mall-shop` | `cd /d %ROOT%\mall-shop && mvn spring-boot:run -Dspring-boot.run.profiles=real` |
| 3 | mall-order | 8083 | `mall-order` | `cd /d %ROOT%\mall-order && mvn spring-boot:run -Dspring-boot.run.profiles=real` |
| 4 | mall-dispatch | 8084 | `mall-dispatch` | `cd /d %ROOT%\mall-dispatch && mvn spring-boot:run -Dspring-boot.run.profiles=real` |
| 5 | **mall-chat** | **8085** | `mall-chat` | `cd /d %ROOT%\mall-chat && mvn spring-boot:run -Dspring-boot.run.profiles=real` |
| 6 | mall-gateway | 8080 | `mall-gateway` | `cd /d %ROOT%\mall-gateway && mvn spring-boot:run -Dspring-boot.run.profiles=real` |

> 写法与 `scripts/start-real.cmd` 完全一致（每服务一窗口、`spring-boot:run`、real profile）。区别只是**手动逐条执行**，便于单独控制。
> 各服务名来自 `application.yml` 的 `spring.application.name`；Nacos 地址 `${MALL_NACOS_ADDR:localhost:8848}`。

---

## 1. 准备（每个 CMD 窗口先执行一遍）

```cmd
chcp 65001
set ROOT=F:\WinData\毕设qoder\mall
set SERVER__PORT=
set JAVA_HOME=F:\WinData\vscode\jdk\java-21-openjdk-21.0.4.0.7-1.win.jdk.x86_64
```

| 设置 | 为什么 |
|---|---|
| `chcp 65001` | 工作区含中文「毕设」，不切 UTF-8 路径会乱码 |
| `set SERVER__PORT=` | 清掉 agent shell 注入的 `SERVER__PORT=14328`，否则 Spring 把它绑成 `server.port` 抢端口 |
| `set JAVA_HOME` | 本机 `java` 已是 OpenJDK 21.0.4，但 `JAVA_HOME` 未设置，**Nacos 的 `startup.cmd` 必须靠它** |

**当前中间件实测状态**（不用盲起）：
- MySQL `localhost:3306/mall_db` → ✅ 已在跑，**不用起**
- Nacos `8848` / Redis `6379` / RabbitMQ `5672` → ❌ 未起，Redis/RabbitMQ 在 WSL

**一个可能踩到的坑**：本地 Maven 仓库没有 `com.carl:mall-common`（各服务 pom 依赖它）。单模块 `spring-boot:run` 不在 reactor 内，若报 `Could not resolve dependencies`，先在项目根目录跑一次：

```bash
cd /f/WinData/毕设qoder/mall && unset SERVER__PORT
mvn -o install -DskipTests -pl mall-common -am
```

（`settings.xml` 已配好 `localRepository`，无需额外参数；install 所需插件均已在本地仓库，离线可行。）

---

## 2. 第 0 步：单独启动 Nacos

real 模式网关用 `lb://mall-xxx`，**Nacos 必须最先起**。

**方式 A —— 只起 Nacos（推荐，最小）**

```cmd
cd /d C:\nacos\bin
startup.cmd -m standalone
```

**方式 B —— 用现成脚本（顺带拉起 WSL Redis + RabbitMQ）**

```cmd
cd /d F:\WinData\毕设qoder\mall\scripts
start-infra.cmd
```

该脚本做三件事：`startup.cmd -m standalone`、`wsl -u root service redis-server start`、`wsl -u root service rabbitmq-server start`。MySQL 不在其中（已在跑）。

**方式 C —— 中文路径乱码时**

`C:\nacos` 是已建好的 ASCII 目录 junction（指向 `F:\WinData\毕设\nacos`），专门绕开中文路径问题。若方式 A/B 的 Nacos 窗口报路径乱码，一律改用 `C:\nacos\bin\startup.cmd`。

> ⚠️ **不要用 Git Bash 跑 `startup.sh`**：它会生成 `/c/...` POSIX 路径，Windows JVM 不认，报 `No such file /c/nacos/logs/nacos_gc.log`。必须用 Windows `startup.cmd`。

**就绪判断**（约 20–30 秒）：

```bash
curl http://localhost:8848/nacos/v1/console/health/readiness
```

控制台：http://localhost:8848/nacos （nacos/nacos）。

---

## 3. 逐个单独启动 6 个服务

> 每开一个新 CMD 窗口，先执行 §1 的准备命令，再执行下面对应的一条。
> **建议每起完一个等 10–15 秒**，等它注册进 Nacos 再起下一个。
> `mvn spring-boot:run` 每次从源码编译 → **后端改动自动生效，无需重打包 jar**。

### 3.1 mall-user（8081）

```cmd
cd /d %ROOT%\mall-user
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos + MySQL。启动成功后：
```bash
curl http://localhost:8081/actuator/health
```

### 3.2 mall-shop（8082）

```cmd
cd /d %ROOT%\mall-shop
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos + MySQL。检查：`curl http://localhost:8082/actuator/health`

### 3.3 mall-order（8083）

```cmd
cd /d %ROOT%\mall-order
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos + MySQL + **RabbitMQ**（延迟关单/Outbox）+ Redis（缓存）。起之前确认 WSL 的 5672/6379 已就绪（方式 B 会顺带起）。
检查：`curl http://localhost:8083/actuator/health`

### 3.4 mall-dispatch（8084）

```cmd
cd /d %ROOT%\mall-dispatch
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos + Redis（GEO 骑手在线）+ RabbitMQ。检查：`curl http://localhost:8084/actuator/health`

### 3.5 mall-chat（8085）—— 新增的聊天服务

```cmd
cd /d %ROOT%\mall-chat
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos + MySQL（`t_chat_session` / `t_chat_message`）+ **mall-order 已启动**（`ensureSession` 会通过 `OrderClient` 调 `GET /internal/order/{orderNo}/participants` 校验订单参与者）。

聊天相关端点：
- STOMP 端点 `/ws/chat`（网关对 `/ws/**` 放行，token 走查询参数）
- REST：`/api/chat/session/ensure`、`/api/chat/sessions`、`/api/chat/session/{id}/messages`、`/api/chat/unread`

检查：`curl http://localhost:8085/actuator/health`

### 3.6 mall-gateway（8080）—— 放最后

```cmd
cd /d %ROOT%\mall-gateway
mvn spring-boot:run -Dspring-boot.run.profiles=real
```

依赖：Nacos 里 5 个服务已注册（路由用 `lb://mall-xxx`）。网关 real 已配：
- `/api/chat/**`（StripPrefix=1）→ `lb://mall-chat`
- `/ws/chat**` → `lb://mall-chat`
- `/ws/**` → `lb://mall-order`

检查：`curl http://localhost:8080/actuator/health`（网关白名单含 `/actuator/**`）

---

## 4. 只起部分服务时的依赖说明

| 想单独起 | 最少还需要 | 说明 |
|---|---|---|
| mall-user / mall-shop | Nacos + MySQL | 可独立起 |
| mall-order | + RabbitMQ + Redis | 缺 MQ 会连不上 |
| mall-dispatch | + Redis + RabbitMQ | GEO / 派单依赖 |
| **mall-chat** | **+ mall-order 必须在跑** | 建会话时调 order 的参与者接口；只测 health 可单独起 |
| mall-gateway | + 前述服务已注册 | 否则 `lb://` 解析失败，请求 503 |

> 如果只是想验证 chat 的 health 或看日志，可以**只起 Nacos + mall-chat** 两个；要跑通聊天链路则必须把 order 也起上。

---

## 5. 每起一个，怎么确认成功

三选一（推荐组合用）：

```bash
# ① 服务自身健康（最直接）
curl http://localhost:8085/actuator/health

# ② Nacos 里是否注册
curl "http://localhost:8848/nacos/v1/ns/instance/list?serviceName=mall-chat"

# ③ 控制台肉眼确认
#    http://localhost:8848/nacos → 服务管理 → 服务列表，6 个 mall-xxx 均应 UP
```

> 所有服务经 `mall-common` 引入了 `spring-boot-starter-actuator`，`management.endpoints.web.exposure.include` 含 `health,info,prometheus,metrics`。
> Windows `netstat` / `Get-NetTCPConnection -State Listen` 对 WSL 转发端口不可靠，判活优先用 `curl /actuator/health`。

窗口日志里看到 `Started XxxApplication` 且无 `Client not connected`、`Connection refused` 即为成功。

---

## 6. 全量验证（6 个都起来之后）

```bash
# Nacos 就绪 + 网关健康
curl http://localhost:8848/nacos/v1/console/health/readiness
curl http://localhost:8080/actuator/health

# 35 项全链路冒烟（走网关 8080）
node /f/WinData/毕设qoder/mall/scripts/smoke-real.mjs
```

**聊天模块专项**（`messages` 接口的 `role` 现在是必填）：

```bash
BASE=http://localhost:8080
TOKEN=$(curl -s -X POST $BASE/api/user/login -H "Content-Type: application/json" -d '{"username":"<账号>","password":"<密码>"}' | python -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")

curl -s -X POST $BASE/api/chat/session/ensure -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"orderNo":"<真实订单号>","peerType":"SHOP","role":"USER"}'
curl -s "$BASE/api/chat/session/1/messages?role=USER&limit=30" -H "Authorization: Bearer $TOKEN"
curl -s "$BASE/api/chat/unread?role=USER" -H "Authorization: Bearer $TOKEN"
```

前端（需页面验收时，另开一个窗口）：

```bash
cd /f/WinData/毕设qoder/mall/mall-h5
npm run dev
```

`@stomp/stompjs 7.5.0` 已装，`/api`、`/ws` 代理已配好，无需 `npm install`。

---

## 7. 单独停 / 全停

**单独停**：切到对应服务窗口按 `Ctrl+C`（`spring-boot:run` 会优雅关闭并注销 Nacos 实例）。

**按端口停某个服务**（PowerShell 工具直接跑，别嵌进 bash 双引号）：

```powershell
$port = 8085
Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue | ForEach-Object { Stop-Process -Id $_.OwningProcess -Force -Confirm:$false }
```

**全停所有 mall 服务**：

```powershell
Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -like '*mall-*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -Confirm:$false }
```

> ⚠️ 别误杀 VSCode 的 Java 语言服务（命令行含 `redhat.java`），上面的 `-like '*mall-*'` 已避开。

**停 Nacos**：`C:\nacos\bin\shutdown.cmd`
**停 WSL 中间件**：`wsl -u root service redis-server stop` / `wsl -u root service rabbitmq-server stop`

---

## 8. 排障速查

| 现象 | 原因 / 处理 |
|---|---|
| 服务抢端口 / 端口不对 | `SERVER__PORT` 注入 → 每个窗口 `set SERVER__PORT=`，或加 `-Dspring-boot.run.arguments=--server.port=808X` |
| `Client not connected, current status:STARTING` | Nacos 没起来或还没就绪 → 先跑 §2，等 20–30 秒 |
| 中文路径乱码 / Nacos 起不来 | `chcp 65001`；Nacos 用 `C:\nacos\bin\startup.cmd`（ASCII junction） |
| `No such file /c/nacos/logs/nacos_gc.log` | 误用 Git Bash `startup.sh` → 换 Windows `startup.cmd` |
| `Could not resolve dependencies ... mall-common` | 本地仓库缺 `com.carl:mall-common` → 跑 §1 末尾的 `mvn -o install -pl mall-common -am` |
| 网关 503 / `Unable to find instance` | 服务未注册进 Nacos → 看控制台服务列表，等 UP 后再请求 |
| RabbitMQ / Redis 连不上 | WSL 未起 → `start-infra.cmd` 或 `wsl -u root service ... start`；判活用 `curl`，别信 `netstat` |
| 聊天建会话报「订单不存在」 | `mall-order` 没起，或 `orderNo` 不是真实订单 |
| 聊天报「骑手未接单，暂不可聊天」 | 订单 `riderId` 为空（未接单 / 自提单），符合后端校验 |
| 历史接口 400 | `GET /chat/session/{id}/messages` 的 `role` 必填（P0 归属校验新增） |
| 判 java 进程 | 用 PowerShell 工具直接跑 `Get-CimInstance Win32_Process -Filter "Name='java.exe'"`，别嵌进 bash 双引号 |

---

## 9. 与 `start-real.cmd` 的关系

| | 本文档（手动单开） | `scripts/start-real.cmd` |
|---|---|---|
| 方式 | 逐条复制、各开窗口 | 一键拉起 6 个窗口 |
| 适用 | 调试单个服务 / 只起部分 / 排查 | 一次性全起 |
| 命令写法 | **完全相同**（`mvn spring-boot:run -Dspring-boot.run.profiles=real`） | 同左 |
| 顺序 | Nacos → 5 服务 → chat → gateway | 同左 |

> `start-real.cmd` 已于本次补上 `mall-chat(8085)` 一条，两种方式的命令是同一套。
