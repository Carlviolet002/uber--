#!/bin/bash
echo "=== 存活 java 进程数 ==="
ps -ef | grep "mall-" | grep -v grep | wc -l

echo "=== 各服务健康端点 ==="
for p in 8081 8082 8083 8084 8085 8080; do
  code=$(curl -s -m 3 -o /dev/null -w "%{http_code}" "http://127.0.0.1:${p}/actuator/health")
  echo "port ${p}: ${code}"
done

echo "=== Nacos 注册实例 ==="
for s in mall-user mall-shop mall-order mall-dispatch mall-chat mall-gateway; do
  resp=$(curl -s -m 5 "http://127.0.0.1:8848/nacos/v1/ns/instance/list?serviceName=${s}")
  n=$(echo "$resp" | grep -o '"ip"' | wc -l)
  echo "${s}: ${n} instance(s)"
done

echo "=== gateway.log 全文 ==="
cat /home/carl/mall/logs/gateway.log

echo "=== user.log 最后 15 行 ==="
tail -15 /home/carl/mall/logs/user.log
