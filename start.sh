#!/bin/bash
cd ~/mall-jars
unset SERVER__PORT

WIN_HOST=$(cat /etc/resolv.conf | grep nameserver | awk '{print $2}')

# 地址变量：在 WSL 的写 localhost，在 Win 的写 $WIN_HOST
export MALL_NACOS_ADDR="$WIN_HOST:8848"
export MALL_MYSQL_URL="jdbc:mysql://$WIN_HOST:3306/mall_db?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
export MALL_REDIS_HOST=localhost
export MALL_RABBIT_HOST=localhost
export JAVA_OPTS="-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"

run() {
  nohup java $JAVA_OPTS -jar "$1" --spring.profiles.active=real --server.port="$2" \
    > "logs/$3.log" 2>&1 &
  echo "$3 started, pid=$!"
}

# 顺序：基础服务先起，gateway 最后
run mall-user-0.0.1-SNAPSHOT.jar     8081 user
run mall-shop-0.0.1-SNAPSHOT.jar     8082 shop
run mall-order-0.0.1-SNAPSHOT.jar    8083 order
run mall-dispatch-0.0.1-SNAPSHOT-exec.jar 8084 dispatch
run mall-chat-0.0.1-SNAPSHOT.jar     8085 chat
sleep 15
run mall-gateway-0.0.1-SNAPSHOT.jar  8080 gateway
