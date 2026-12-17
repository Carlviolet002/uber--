@echo off
REM =========================================================================
REM One-click launch mall backend in REAL mode (6 services, incl. mall-chat).
REM Each service opens in its own new window (cmd /k keeps logs visible).
REM
REM Services: gateway 8080 / user 8081 / shop 8082 / order 8083
REM           dispatch 8084 / chat 8085
REM
REM Prerequisite: these must already be running before you launch:
REM   Nacos 8848, Redis 6379, RabbitMQ 5672, MySQL database mall_db
REM
REM Usage: double-click this file, or run:  start-real-with-chat.cmd
REM After ~25s, verify with:  node mall/scripts/smoke-real.mjs
REM =========================================================================

REM Clear any injected dynamic port so yml ports take effect.
REM (We also pass --server.port explicitly, which always wins over env.)
chcp 65001 >nul
cd /d "F:\WinData\毕设\nacos\bin"
start "Nacos Standalone" cmd /k "startup.cmd -m standalone"
timeout /t 60 /nobreak >nul
cd /d "F:\WinData\毕设qoder"

set JAVA_OPTS=-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8
set PROFILE=--spring.profiles.active=real
set BASE=%~dp0mall

REM =========================================================================
REM 外部化配置覆盖（取消注释即生效；不设则用各 yml 中的默认值，行为完全不变）
REM   MALL_JWT_SECRET                         JWT 签名密钥（user/shop/gateway 三处统一来源）
REM   MALL_MYSQL_PASS / MALL_REDIS_PASS / MALL_RABBIT_PASS   中间件密码
REM   MALL_ORDER_PAY_TIMEOUT_MINUTES          延迟关单分钟数（验收 B 用例时设 1）
REM   MALL_DISPATCH_STRATEGY / MALL_DISPATCH_WEIGHTS_W1..W5  派单算法调参
REM   MALL_SERVICES_USER_URL/SHOP_URL/ORDER_URL/DISPATCH_URL 服务间地址
REM   SERVER_PORT                             各服务端口（兼防 SERVER__PORT 注入冲突）
REM =========================================================================
REM   【更省事的调参入口：config/application-real.yml】
REM   Spring Boot 会自动加载 jar 外的 ./config/application-real.yml，可覆盖各 yml 默认值。
REM   改值只需重启对应服务，无需改源码、无需重新打包；该文件不存在则完全回退默认值。
REM   优先级：下面 set 的环境变量 > 该文件 > jar 内 yml。
REM =========================================================================
REM set MALL_JWT_SECRET=mall-dispatch-bishe-jwt-secret-key-2026-carl-ok-1234567890
REM set MALL_MYSQL_PASS=mall@123
REM set MALL_REDIS_PASS=redispass
REM set MALL_RABBIT_PASS=mall@123
REM set MALL_ORDER_PAY_TIMEOUT_MINUTES=15
REM set MALL_DISPATCH_STRATEGY=B
REM set MALL_SERVICES_USER_URL=http://localhost:8081

start "mall-gateway"  cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-gateway\target\mall-gateway-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8080"
start "mall-user"     cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-user\target\mall-user-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8081"
start "mall-shop"     cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-shop\target\mall-shop-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8082"
start "mall-order"    cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-order\target\mall-order-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8083"
start "mall-dispatch" cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-dispatch\target\mall-dispatch-0.0.1-SNAPSHOT-exec.jar %PROFILE% --server.port=8084"
start "mall-chat"     cmd /k "chcp 65001 >nul & java %JAVA_OPTS% -jar %BASE%\mall-chat\target\mall-chat-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8085"

echo All 6 services launched in separate windows.
echo Wait about 25 seconds for them to register to Nacos, then run:
echo   node mall/scripts/smoke-real.mjs
