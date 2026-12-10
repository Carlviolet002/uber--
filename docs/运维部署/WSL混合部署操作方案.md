# WSL 混合部署操作方案（服务进 WSL，中间件分离，Win 跑 JMeter）

> 目标拓扑：**6 个 Java 服务部署在 WSL Ubuntu-20.04**；Win 侧跑 Nacos / nginx / MySQL(3306) /
> Docker(3307)；Redis / RabbitMQ 在 WSL 内；JMeter 在 Win 施压。
> 依据：2026-12-08 只读探查（WSL 版本、网络模式、端口、jar、配置占位符）。
> **红线：本方案由你执行，我不代跑服务 / 打包 / 启停中间件。**

---

## 〇、先看清现状（探查结论，决定方案走向）

| 探查项 | 实测结果 | 影响 |
|---|---|---|
| WSL 发行版 | Ubuntu-20.04.6，WSL2 | OK |
| `.wslconfig` | `networkingMode=mirrored` | ⚠️ **未生效** |
| WSL 实际 IP | `192.168.231.209`，DNS `10.255.255.254`，网关 `192.168.231.57` | 这是 **NAT 模式**特征 |
| WSL → 127.0.0.1 端口 | 8848/9848/3307/6379/5672/8080/8086 全 CLOSED，仅 **3306 OPEN** | 中间件都还没起 |
| WSL → 宿主网关 192.168.231.57 | 8848/3306/3307/6379/5672 全 CLOSED | 即使按 NAT 写地址也连不上（服务没起） |
| `~/mall/` 里的 jar | 6 个 jar + start.sh，时间戳 **11-19** | 🔴 **旧包**，分片改造后代码已变，必须重打包 |
| 现有 start.sh | 假设所有中间件走 127.0.0.1，且只支持 `real` 单模式 | 🔴 需改造（支持 sharding + 环境变量） |

**结论**：当前是「配置写了 mirrored 但实际跑 NAT + 中间件全停 + jar 是旧包」。**第一步必须先让 mirrored 生效**，否则整条链路的地址都要按 NAT 重写，且 JMeter 从 Win 访问 WSL 服务会多一层端口转发。

---

## 一、目标地址表（mirrored 生效后，全部用 127.0.0.1）

| 组件 | 位置 | 地址 | 说明 |
|---|---|---|---|
| Nacos | Win | `127.0.0.1:8848` | WSL 内用 127.0.0.1 可达（mirrored 共享回环） |
| MySQL ds0 | Win | `127.0.0.1:3306` | 同上 |
| MySQL ds1 | Win Docker | `127.0.0.1:3307` | Docker Desktop 经 WSL2 转发 |
| nginx | Win | `127.0.0.1:8086` | 反代到 WSL 网关 8080 |
| Redis | **WSL 内** | `127.0.0.1:6379` | 服务与 Redis 同在 WSL |
| RabbitMQ | **WSL 内** | `127.0.0.1:5672` | 同上 |
| 6 服务 | **WSL 内** | `127.0.0.1:8081~8085, 8080` | Nacos 注册 IP 填 127.0.0.1 |
| JMeter | Win | 目标 `http://localhost:8080` | mirrored 下 localhost 直达 WSL 网关 |

> ⚠️ mirrored 的判定标准：WSL 里 `hostname -I` 应给出与 Windows 相同的局域网 IP（不是 192.168.231.x），
> 且 `curl -s http://127.0.0.1:8848/nacos/v1/console/health/readiness` 能通。

---

## 二、第一步：让 mirrored 模式真正生效（🔴 最关键）

`.wslconfig` 已经写好了，但 WSL 实例没重启过，所以还是 NAT。执行：

```powershell
wsl --shutdown        # 会停掉所有 WSL 实例，包括 docker-desktop
```

⚠️ **执行前确认**：没有其他 WSL 任务在跑；`wsl --shutdown` 会同时停掉 docker-desktop，Win 上的 Docker 容器需随后恢复。

然后重新进入 WSL 并验证：

```bash
wsl -e bash -lc "hostname -I; curl -s http://127.0.0.1:8848/nacos/v1/console/health/readiness; echo"
```

- 若 `hostname -I` 变成 Win 的局域网 IP（如 192.168.0.123），且 curl 有响应 → mirrored 生效，继续。
- 若仍是 `192.168.231.x` → 说明 WSL 版本不支持或配置未加载，跳到文末「备选：NAT 模式」。

---

## 三、第二步：Win 侧中间件就绪

按你既定分工，以下都**在 Windows 上启动**（命令在 Win 终端执行）：

```cmd
REM 1) Nacos（若未起）
cd F:\WinData\LearningProject\nacos\bin
startup.cmd -m standalone

REM 2) MySQL 3306 —— 确认 Windows 服务已启动
net start MySQL80

REM 3) Docker 映射 3307（ds1）—— 用 docker ps 验证，netstat 查不到
docker ps --format "{{.Names}}  {{.Ports}}"
REM 预期看到 0.0.0.0:3307->3306/tcp

REM 4) nginx 8086（用现成脚本，junction 避开中文路径）
F:\mall-nginx-cfg\start-nginx.cmd
```

验收（Win 侧）：

```cmd
curl http://localhost:8848/nacos/v1/console/health/readiness
curl http://localhost:8086/
docker ps --format "{{.Ports}}"
```

---

## 四、第三步：WSL 内启动 Redis / RabbitMQ

在 WSL 终端执行：

```bash
# Redis（mirrored 下绑定 127.0.0.1 即可；若配了密码用 redispass）
redis-server --daemonize yes
# 或：sudo service redis-server start

# RabbitMQ
sudo service rabbitmq-server start
```

验收（WSL 内）：

```bash
redis-cli -a redispass ping          # 预期 PONG
rabbitmqctl status | head -5         # 预期有节点信息
for p in 6379 5672; do ss -lntp | grep -q ":$p" && echo "$p OPEN" || echo "$p CLOSED"; done
```

> 注意：Redis 和 RabbitMQ 只服务 WSL 内的 Java 进程，不需要暴露给 Win。

---

## 五、第四步：重新打包并传 jar 到 WSL（🔴 代码改了必须做）

`~/mall/` 里的 jar 是 11-19 的，而当前有分片改造的未提交改动。在 `F:\WinData\毕设qoder\mall` 下重新打包：

```bash
mvn -o clean package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway,mall-chat -am -Dmaven.repo.local=F:/WinData/vscode/maven3.9.9/local-maven-repository
```

★ 打包前先停掉 WSL 里可能残留的 java 进程（jar 文件锁）：

```bash
pkill -f 'java -jar' || true
```

把新 jar 拷进 WSL（在 WSL 里执行，中文路径在 Linux 下没问题）：

```bash
cd ~/mall
cp /mnt/f/WinData/毕设qoder/mall/mall-user/target/mall-user-0.0.1-SNAPSHOT.jar .
cp /mnt/f/WinData/毕设qoder/mall/mall-shop/target/mall-shop-0.0.1-SNAPSHOT.jar .
cp /mnt/f/WinData/毕设qoder/mall/mall-order/target/mall-order-0.0.1-SNAPSHOT.jar .
cp /mnt/f/WinData/毕设qoder/mall/mall-dispatch/target/mall-dispatch-0.0.1-SNAPSHOT-exec.jar .   # 注意 -exec.jar
cp /mnt/f/WinData/毕设qoder/mall/mall-chat/target/mall-chat-0.0.1-SNAPSHOT.jar .
cp /mnt/f/WinData/毕设qoder/mall/mall-gateway/target/mall-gateway-0.0.1-SNAPSHOT.jar .
ls -la --time-style=long-iso *.jar        # 确认时间戳变成今天
```

---

## 六、第五步：改造 WSL 启动脚本（支持 real / real,sharding）

现有 `~/mall/start.sh` 只支持 real 单模式，且没设分片数据源环境变量。需替换成下面这版。

⚠️ **写含 `$` 的脚本到 WSL 必须用 base64 传输**，直接 `wsl bash -c 'cat > file <<EOF'` 会被提前展开变量：

```bash
# 在 Win（Git Bash）里生成并传输：
base64 -w0 wsl-start-new.sh | wsl -e bash -c 'base64 -d > /home/carl/mall/start.sh && chmod +x /home/carl/mall/start.sh'
```

新脚本内容（保存为 `wsl-start-new.sh` 后按上面传输）：

```bash
#!/bin/bash
cd /home/carl/mall || exit 1
unset SERVER__PORT

MODE="${1:-real}"          # real 或 sharding
HOST=127.0.0.1

# 公共：Nacos / MySQL / Redis / Rabbit 均走 127.0.0.1（mirrored 下 Win+WSL 共享回环）
export MALL_NACOS_ADDR="${HOST}:8848"
export MALL_MYSQL_URL="jdbc:mysql://${HOST}:3306/mall_db?serverTimezone=Asia/Shanghai&useSSL=false&rewriteBatchedStatements=true&allowPublicKeyRetrieval=true"
export MALL_REDIS_HOST="${HOST}"
export MALL_RABBIT_HOST="${HOST}"
export JAVA_OPTS="-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"

# 分片模式：ds0=Win 3306，ds1=Win Docker 3307（环境变量名来自代码）
if [ "$MODE" = "sharding" ]; then
  export MALL_SHARD_DS0_URL="jdbc:mysql://${HOST}:3306/mall_db?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
  export MALL_SHARD_DS1_URL="jdbc:mysql://${HOST}:3307/mall_db?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
  export MALL_CHAT_DS0_URL="$MALL_SHARD_DS0_URL"
  export MALL_CHAT_DS1_URL="$MALL_SHARD_DS1_URL"
  PROFILE="real,sharding"
else
  PROFILE="real"
fi

mkdir -p logs
echo "[precheck] waiting Nacos..."
for i in $(seq 1 30); do
  curl -sf "http://${HOST}:8848/nacos/v1/console/health/readiness" >/dev/null 2>&1 && break
  sleep 1
done

start_one() {
  local jar="$1" port="$2" name="$3"
  if curl -sf -m 2 "http://127.0.0.1:${port}/actuator/health" >/dev/null 2>&1; then
    echo "[skip] ${name} already on ${port}"; return
  fi
  setsid java ${JAVA_OPTS} -jar "${jar}" \
    --spring.profiles.active=${PROFILE} \
    --server.port="${port}" \
    --spring.cloud.nacos.discovery.ip=127.0.0.1 \
    > "logs/${name}.log" 2>&1 < /dev/null &
  echo "[start] ${name} pid=$!"
}

start_one mall-user-0.0.1-SNAPSHOT.jar          8081 user
start_one mall-shop-0.0.1-SNAPSHOT.jar          8082 shop
start_one mall-order-0.0.1-SNAPSHOT.jar         8083 order
start_one mall-dispatch-0.0.1-SNAPSHOT-exec.jar 8084 dispatch
start_one mall-chat-0.0.1-SNAPSHOT.jar          8085 chat
start_one mall-gateway-0.0.1-SNAPSHOT.jar       8080 gateway

echo "[done] mode=${PROFILE}; verify: curl http://127.0.0.1:8080/actuator/health"
```

**关键点**：
- 分片环境变量名来自代码：`MALL_SHARD_DS0_URL`/`DS1_URL`（order）、`MALL_CHAT_DS0_URL`/`DS1_URL`（chat）。
- `--spring.cloud.nacos.discovery.ip=127.0.0.1` 必须显式给，否则会注册成 WSL 的 eth IP，Win 侧 JMeter 经网关调用时找不到。
- `setsid ... &` 是 WSL 后台保活的正确姿势，别用 `nohup ... &`（父 shell 退出易被回收）。

---

## 七、第六步：启动服务并验收

```bash
cd ~/mall
./start.sh sharding        # 论文需要跨片数据，用分片模式；普通模式用 ./start.sh
sleep 20
for p in 8080 8081 8082 8083 8084 8085; do
  curl -sf http://127.0.0.1:${p}/actuator/health && echo " <- $p UP" || echo "$p DOWN"
done
grep -c "Actual SQL" logs/order.log    # >0 才说明分片真的生效
```

再从 Win 侧验收（mirrored 下 localhost 直达 WSL）：

```cmd
curl http://localhost:8080/actuator/health
curl -I http://localhost:8086/
```

---

## 八、第七步：Win 跑 JMeter

```cmd
cd F:\WinData\毕设qoder\mall\scripts
run-bench.cmd 10 10 30
```

- JMeter 目标填 `http://localhost:8080`（mirrored 下即 WSL 网关）。
- 产出 `bench-reports/r<时间戳>/result.jtl` + `report/index.html`——正好补上论文图 6-1 缺的截图。
- ⚠️ 仍要注意单用户 token 触发限购导致秒杀 TPS 虚高（详见《毕业论文数据重测操作方案》Step 5）。

---

## 九、备选：如果 mirrored 始终不生效（NAT 模式）

若第二步验证失败，不要硬刚，按 NAT 规则改地址：

| 方向 | 地址写法 |
|---|---|
| WSL → Win 的 Nacos/MySQL | 用 Win 局域网 IP（Win `ipconfig` 查，如 `192.168.0.123`），**不要用** `/etc/resolv.conf` 的 `10.255.255.254`（假 DNS） |
| Win → WSL 的服务 | 优先试 `localhost:8080`（WSL2 自动端口转发可能可用）；不通则用 WSL IP `192.168.231.209:8080` |
| 服务注册 IP | 改成 Win 可访问的 IP，不能写 127.0.0.1 |
| Redis/RabbitMQ | 仍在 WSL 内，服务用 127.0.0.1 访问，不变 |

NAT 下所有 `MALL_*` 环境变量里的 `127.0.0.1` 都要按上表替换。

---

## 十、踩坑清单

1. 🔴 `wsl --shutdown` 会停掉 docker-desktop，Win 侧 3307 需恢复。
2. 🔴 mirrored 生效前不要写任何依赖 127.0.0.1 跨端互通的脚本，否则全连不上。
3. 🔴 往 WSL 写含 `$` 的脚本必须 base64 传输，heredoc 会提前展开变量。
4. 🔴 jar 是 11-19 旧包，代码改了必须重打包；dispatch 用 `*-exec.jar`。
5. 🔴 jar 文件锁：传 jar 前先 `pkill -f 'java -jar'`。
6. Nacos 注册 IP 显式指定 127.0.0.1，否则 Win 侧调不到。
7. 分片模式必须 `./start.sh sharding`，且 3307 在线，否则跨片测试假失败。
8. Redis/RabbitMQ 在 WSL 内，别去 Win 找它们。
9. nginx 在 Win，用 `F:/mall-nginx-cfg/` 的 ASCII junction 启动，别在中文目录裸跑。
10. 环境变量名区分：普通模式 `MALL_MYSQL_URL`，分片模式 `MALL_SHARD_DS0_URL`/`MALL_CHAT_DS0_URL`。
