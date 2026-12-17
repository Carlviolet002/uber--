@echo off
REM =========================================================================
REM  ONE-CLICK launcher: nginx + Nacos + all 6 microservices (REAL mode)
REM
REM  Usage:
REM    start-real.cmd              three databases (nginx + Nacos + Redis + Rabbit + 6 services)
REM    start-real.cmd sharding     real + sharding  (order shards on Docker 3307+3308)
REM    start-real.cmd single       all MySQL traffic on 3309
REM    start-real.cmd check        environment check only, start nothing
REM
REM  What this script starts:
REM    0) Nacos 8848 (if down), Redis 6379 / RabbitMQ 5672 via WSL (if down)
REM    1) user 8081 -> shop 8082 -> order 8083 -> dispatch 8084 -> chat 8085 -> gateway 8080
REM    2) nginx 8086 (CDN + WS proxy) via config\nginx\start-nginx.cmd
REM
REM  Notes for this project layout:
REM    - dispatch fat jar is *-exec.jar, the plain jar is thin (no main class)
REM    - SERVER__PORT must be cleared, otherwise Spring binds it as server.port
REM    - start order is user -> shop -> order -> dispatch -> chat -> gateway
REM      (chat calls order's internal API, order calls user/shop)
REM    - nginx 1.20.2 is an ANSI build and cannot open Chinese paths, so
REM      start-nginx.cmd creates ASCII junctions (F:\mall-nginx-cfg etc.) for it.
REM    - sharding requires all three databases. No fallback.
REM =========================================================================

setlocal EnableExtensions
chcp 65001 >nul

REM 🔴 强制 System32 优先：从 git-bash / AI 会话调用本脚本时，PATH 里 GNU timeout
REM    会劫持 `timeout /t N`（报 invalid time interval，等待全部失效），
REM    Nacos 45s 就绪等待与 6 服务 8s 间隔全部归零 → 服务连不上 Nacos 集体退场。
REM    前置 System32 后 timeout/netstat/findstr/tasklist 一律走 Windows 原生版本。
set "PATH=%SystemRoot%\System32;%SystemRoot%;%PATH%"

set "MODE=%~1"
if "%MODE%"=="" set "MODE=sharding"
if /i not "%MODE%"=="single" if /i not "%MODE%"=="sharding" if /i not "%MODE%"=="check" goto :abort

set "JAVA_OPTS=-Dmall.launcher=mall-local-trade -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"
set "BASE=%~dp0mall"
set "PROFILE=--spring.profiles.active=real"

REM clear injected dynamic port for this shell and every child window
set "SERVER__PORT="

echo =========================================================
echo  mall one-click launcher   mode=%MODE%
echo  base=%BASE%
echo =========================================================

REM ---------------------------------------------------------------- preflight
if not exist "%BASE%\mall-order\target\mall-order-0.0.1-SNAPSHOT.jar" goto :no_jar
if not exist "%BASE%\mall-dispatch\target\mall-dispatch-0.0.1-SNAPSHOT-exec.jar" goto :no_jar

REM ---------------------------------------------------------- port occupancy
REM check mode inspects CURRENT state, so running services are not an error there.
if /i "%MODE%"=="check" goto :middleware_detection
for %%P in (8080 8081 8082 8083 8084 8085) do (
    call :check_port %%P >nul 2>&1
    if not errorlevel 1 (
        echo [FAIL] port %%P already in use
        goto :abort
    )
)
for %%M in (gateway user shop order chat) do if not exist "%BASE%\mall-%%M\target\mall-%%M-0.0.1-SNAPSHOT.jar" goto :no_jar
set "SERVER_SHUTDOWN=graceful"
set "SPRING_LIFECYCLE_TIMEOUT_PER_SHUTDOWN_PHASE=25s"
if /i "%MODE%"=="single" (
    if not defined SPRING_DATA_REDIS_DATABASE set "SPRING_DATA_REDIS_DATABASE=14"
    if not defined SPRING_RABBITMQ_VIRTUAL_HOST set "SPRING_RABBITMQ_VIRTUAL_HOST=mall_single_3309"
    if not defined SPRING_CLOUD_NACOS_DISCOVERY_GROUP set "SPRING_CLOUD_NACOS_DISCOVERY_GROUP=MALL_SINGLE_3309"
)

REM --------------------------------------------------- middleware detection
:middleware_detection
if /i "%MODE%"=="single" (
    set "MYSQL1=SKIP"
    set "MYSQL2=SKIP"
    set "MYSQL3=SKIP"
    goto :single_probe
)
call :check_port 3306 >nul 2>&1
if errorlevel 1 (set "MYSQL1=0") else (set "MYSQL1=1")
call :check_port 3307 >nul 2>&1
if errorlevel 1 (set "MYSQL2=0") else (set "MYSQL2=1")
call :check_port 3308 >nul 2>&1
if errorlevel 1 (set "MYSQL3=0") else (set "MYSQL3=1")
:single_probe
call :check_port 3309 >nul 2>&1
if errorlevel 1 (set "MYSQL4=0") else (set "MYSQL4=1")
set "NACOS_PORT=8848"
if /i "%MALL_NACOS_ADDR%"=="127.0.0.1:18848" set "NACOS_PORT=18848"
if /i "%MALL_NACOS_ADDR%"=="localhost:18848" set "NACOS_PORT=18848"
call :check_port %NACOS_PORT% >nul 2>&1
if errorlevel 1 (set "NACOS=0") else (set "NACOS=1")
call :check_port 6379 >nul 2>&1
if errorlevel 1 (set "REDIS=0") else (set "REDIS=1")
call :check_port 5672 >nul 2>&1
if errorlevel 1 (set "RABBIT=0") else (set "RABBIT=1")
call :check_port 8086 >nul 2>&1
if errorlevel 1 (set "NGINX=0") else (set "NGINX=1")

echo.
echo   mysql1  3306 : %MYSQL1%
echo   mysql2  3307 : %MYSQL2%
echo   mysql3  3308 : %MYSQL3%
echo   single  3309 : %MYSQL4%
echo   nacos  %NACOS_PORT% : %NACOS%
echo   redis   6379 : %REDIS%
echo   rabbit  5672 : %RABBIT%
echo   nginx   8086 : %NGINX%
echo.

if /i not "%MODE%"=="sharding" if "%MYSQL4%"=="0" (
    echo [FAIL] MySQL 3309 is not reachable.
    goto :abort
)
if /i not "%MODE%"=="single" if "%MYSQL1%"=="0" (
    echo [FAIL] MySQL 3306 is not reachable. Start MySQL and rerun.
    goto :abort
)
if /i not "%MODE%"=="single" if "%MYSQL3%"=="0" (
    echo [FAIL] MySQL 3308 is not reachable.
    goto :abort
)
if /i not "%MODE%"=="single" if "%MYSQL2%"=="0" (
    echo [FAIL] MySQL 3307 is not reachable. Start MySQL and rerun.
    goto :abort
)

if /i "%MODE%"=="check" goto :check_done

REM -------------------------------------------------- middleware auto start
if "%NACOS%"=="1" goto :nacos_done
if "%NACOS_PORT%"=="18848" (
    echo [FAIL] configured Nacos 18848 is offline. No alternate instance started.
    goto :abort
)
echo [..]   starting Nacos ^(about 45s^)...
if exist "C:\nacos\bin\startup.cmd" (
    start "nacos" /min cmd /c "cd /d C:\nacos\bin && startup.cmd -m standalone"
) else (
    start "nacos" /min cmd /c "cd /d F:\WinData\毕设\nacos\bin && startup.cmd -m standalone"
)
timeout /t 45 /nobreak >nul
:nacos_done

if "%REDIS%"=="1" goto :redis_done
echo [..]   starting Redis via WSL...
wsl -u root -e service redis-server start >nul 2>&1
timeout /t 3 /nobreak >nul
call :check_port 6379 >nul 2>&1
if not errorlevel 1 echo [OK]   redis 6379 up
if errorlevel 1 echo [WARN] redis 6379 still down, run: wsl -u root service redis-server start
:redis_done

if "%RABBIT%"=="1" goto :rabbit_done
echo [..]   starting RabbitMQ via WSL...
wsl -u root -e service rabbitmq-server start >nul 2>&1
timeout /t 8 /nobreak >nul
call :check_port 5672 >nul 2>&1
if not errorlevel 1 echo [OK]   rabbit 5672 up
if errorlevel 1 echo [WARN] rabbit 5672 still down, run: wsl -u root service rabbitmq-server start
:rabbit_done

REM ------------------------------------------------------- sharding decision
if /i "%MODE%"=="single" (
    set "PROFILE=--spring.profiles.active=real,single --mall.sharding.enabled=false"
    if defined MALL_SHARD_SINGLE_USER set "MALL_MYSQL_USER=%MALL_SHARD_SINGLE_USER%"
    if defined MALL_SHARD_SINGLE_PASS set "MALL_MYSQL_PASS=%MALL_SHARD_SINGLE_PASS%"
    echo [OK] all business tables on MySQL 3309
    goto :launch
)
if "%MYSQL2%"=="1" if "%MYSQL3%"=="1" (
    echo [OK]   sharding enabled ^(order shards on 3307/3308, biz tables on 3306^)
    set "PROFILE=--spring.profiles.active=real,sharding"
    goto :launch
)
echo [FAIL] Both flash shards are required.
goto :abort

REM ------------------------------------------------------------------ launch
:launch
echo.
echo ---------------------------------------------------------
echo  starting 6 services, waiting for each health check
echo ---------------------------------------------------------

echo [1/6] user 8081
start "mall-user" cmd /k "cd /d %BASE%\mall-user && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-user-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8081 --logging.file.name=logs\mall-user.log"
call :wait_ready 8081 || goto :abort

echo [2/6] shop 8082
start "mall-shop" cmd /k "cd /d %BASE%\mall-shop && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-shop-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8082 --logging.file.name=logs\mall-shop.log"
call :wait_ready 8082 || goto :abort

echo [3/6] order 8083
start "mall-order" cmd /k "cd /d %BASE%\mall-order && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-order-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8083 --logging.file.name=logs\mall-order.log"
call :wait_ready 8083 || goto :abort

echo [4/6] dispatch 8084  (exec jar)
start "mall-dispatch" cmd /k "cd /d %BASE%\mall-dispatch && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-dispatch-0.0.1-SNAPSHOT-exec.jar %PROFILE% --server.port=8084 --logging.file.name=logs\mall-dispatch.log"
call :wait_ready 8084 || goto :abort

echo [5/6] chat 8085
start "mall-chat" cmd /k "cd /d %BASE%\mall-chat && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-chat-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8085 --logging.file.name=logs\mall-chat.log"
call :wait_ready 8085 || goto :abort

echo [6/6] gateway 8080
start "mall-gateway" cmd /k "cd /d %BASE%\mall-gateway && set SERVER__PORT=&& java %JAVA_OPTS% -jar target\mall-gateway-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8080 --logging.file.name=logs\mall-gateway.log"
call :wait_ready 8080 || goto :abort

REM ------------------------------------------------------------- nginx start
echo.
echo ---------------------------------------------------------
echo  [7/7] starting nginx 8086 (CDN + WS proxy)
echo ---------------------------------------------------------
if "%NGINX%"=="1" (
    echo [SKIP] nginx already running on 8086
    goto :nginx_done
)
set "NGINX_NO_PAUSE=1"
call "%~dp0config\nginx\start-nginx.cmd"
set "NGINX_NO_PAUSE="
if errorlevel 1 (
    echo [WARN] nginx failed to start - CDN/WS features unavailable
    echo         check: %~dp0config\nginx\logs\error.log
) else (
    echo [OK]   nginx started
)
:nginx_done

echo.
echo =========================================================
echo  one-click launch done: nacos + 6 services + nginx
echo =========================================================
echo  health:
echo    curl http://localhost:8080/actuator/health
echo    curl http://localhost:8083/actuator/health
echo  CDN (nginx 8086):
echo    curl -I "http://localhost:8086/api/flash/menu?activityId=1"
echo    first=MISS, second=HIT
echo  WS:  ws://localhost:8086/ws/flash?token=^<jwt^>
echo  smoke:
echo    node mall\scripts\smoke-real.mjs
echo  frontend: http://localhost:8086/  (nginx serves dist)
if /i "%MODE%"=="sharding" (
    echo  sharding check:
    echo    REM set MALL_SHARD_SQL_SHOW=true before startup to collect SQL
    echo    findstr "Actual SQL" mall\mall-order\logs\mall-order.log
    echo    expect: ds0 ::: ... FROM flash_t_order_0 ^(3307^) / ds1 ::: ... FROM flash_t_order_1 ^(3308^)
)
echo =========================================================
echo.
echo logs: mall\<service>\logs\  and  config\nginx\logs\
goto :done

REM ------------------------------------------------------ check-only exit
:check_done
echo.
echo =========================================================
echo  environment check finished, nothing was started
echo  run  start-real.cmd            to launch with sharding
echo  run  start-real.cmd sharding   to launch with sharding
echo  nginx is launched by start-nginx.cmd (via junction for Chinese paths)
echo =========================================================

:done
endlocal
exit /b 0

REM ------------------------------------------------------------- subroutines
:no_jar
echo [FAIL] fat jar not found under %BASE%
echo        build first:
echo          cd /d %BASE%
echo          mvn -o clean package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway,mall-chat -am
goto :abort

:abort
echo.
pause
endlocal
exit /b 1

REM check_port PORT -> errorlevel 0 means the port is reachable
REM NOTE: three probes, no PowerShell (TcpClient exits non-zero on some shells,
REM        which would mark every port DOWN).
REM   1) netstat LISTENING - native ports (3306 / 8848 / 8086).
REM   2) docker ps - Docker-published ports (3307 via WSL2 forwarding, which
REM      shows no LISTENING in Windows netstat).
REM   3) netstat ESTABLISHED - WSL2 services with live connections (Redis 6379,
REM      RabbitMQ 5672) also never show LISTENING on the Windows side.
:check_port
netstat -an | findstr ":%1 " | findstr "LISTENING" >nul 2>&1
if not errorlevel 1 exit /b 0
docker ps --format "{{.Ports}}" 2>nul | findstr ":%1->" >nul 2>&1
if not errorlevel 1 exit /b 0
REM ESTABLISHED fallback ONLY for WSL-forwarded middleware ports.
REM Never apply it to service ports (8080/8083): a stale client connection
REM would make a dead port look occupied and block the whole launcher.
if "%1"=="6379" goto :check_established
if "%1"=="5672" goto :check_established
if "%1"=="3307" goto :check_established
exit /b 1
:check_established
netstat -an | findstr ":%1 " | findstr "ESTABLISHED" >nul 2>&1
exit /b %errorlevel%

:wait_ready
for /L %%I in (1,1,60) do (
    curl.exe -fsS --max-time 2 http://127.0.0.1:%1/actuator/health 2>nul | findstr /C:"UP" >nul
    if not errorlevel 1 exit /b 0
    timeout /t 2 /nobreak >nul
)
echo [FAIL] service on %1 not ready. Inspect module logs.
exit /b 1
