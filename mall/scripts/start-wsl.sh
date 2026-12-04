#!/bin/bash
cd /home/carl/mall || exit 1
unset SERVER__PORT

# WSL mirrored 模式：所有中间件走 127.0.0.1（已实测 8848/9848/3306/6379/5672 全通）
HOST=127.0.0.1
export MALL_NACOS_ADDR="${HOST}:8848"
export MALL_MYSQL_URL="jdbc:mysql://${HOST}:3306/mall_db?serverTimezone=Asia/Shanghai&useSSL=false&rewriteBatchedStatements=true&allowPublicKeyRetrieval=true"
export MALL_REDIS_HOST="${HOST}"
export MALL_RABBIT_HOST="${HOST}"
export JAVA_OPTS="-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"

mkdir -p logs

echo "[precheck] 等待 Nacos 就绪..."
for i in $(seq 1 30); do
  curl -sf "http://${HOST}:8848/nacos/v1/console/health/readiness" > /dev/null 2>&1 && break
  sleep 1
done
echo "[precheck] Nacos ready"

start_one() {
  local jar="$1" port="$2" name="$3"
  if curl -sf -m 2 "http://127.0.0.1:${port}/actuator/health" > /dev/null 2>&1; then
    echo "[skip] ${name} already running on ${port}"
    return
  fi
  setsid java ${JAVA_OPTS} -jar "${jar}" \
    --spring.profiles.active=real \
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

echo "[done] 等待约 20 秒后执行: curl http://127.0.0.1:8080/actuator/health"
