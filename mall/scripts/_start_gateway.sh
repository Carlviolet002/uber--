#!/bin/bash
cd /home/carl/mall || exit 1
setsid java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 \
  -jar mall-gateway-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=real \
  --server.port=8080 \
  --spring.cloud.nacos.discovery.ip=127.0.0.1 \
  > logs/gateway.log 2>&1 < /dev/null &
disown
echo "gateway launched via setsid"
