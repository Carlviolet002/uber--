@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion

REM ============================================================
REM  Restart ONLY mall-order (8083), with an elevated flash rate limit
REM
REM  Usage:
REM     restart-order.cmd              -> profile real
REM     restart-order.cmd sharding     -> profile real,sharding
REM
REM  Why: mall.flash.rate-limit-global defaults to 200/s and is the real
REM       concurrency ceiling for seckill. 5000/s lifts it for JMeter runs.
REM       The per-user limit (mall.flash.rate-limit-user, 5/s) is NOT touched,
REM       so you still need the user pool to avoid 429/限流.
REM ============================================================

set "MODE=%~1"
if "%MODE%"=="" set "MODE=real"

set "BASE=%~dp0mall"
set "JAR=%BASE%\mall-order\target\mall-order-0.0.1-SNAPSHOT.jar"
set "JAVA_OPTS=-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"
set "PROFILE=--spring.profiles.active=real"
if /i "%MODE%"=="sharding" set "PROFILE=--spring.profiles.active=real,sharding"

if not exist "%JAR%" (
    echo [ERROR] jar not found: %JAR%
    echo         build it first:
    echo         cd mall ^&^& mvn -o clean package -DskipTests -pl mall-order -am
    pause
    exit /b 1
)

set "SERVER__PORT="
set "MALL_FLASH_RATE_LIMIT_GLOBAL=5000"

echo [1/3] stopping process listening on 8083 ...
set "KILLED=0"
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /c:"LISTENING" ^| findstr /c:":8083 "') do (
    echo       taskkill /f /pid %%p
    taskkill /f /pid %%p >nul 2>&1
    set "KILLED=1"
)
if "!KILLED!"=="0" echo       nothing on 8083, skip
timeout /t 2 >nul

echo [2/3] starting mall-order on 8083  %PROFILE%
echo       MALL_FLASH_RATE_LIMIT_GLOBAL=5000  ^(user limit stays 5/s^)
cd /d "%BASE%\mall-order"
start "mall-order" cmd /k "cd /d %BASE%\mall-order && set SERVER__PORT=&& set MALL_FLASH_RATE_LIMIT_GLOBAL=5000&& java %JAVA_OPTS% -jar target\mall-order-0.0.1-SNAPSHOT.jar %PROFILE% --server.port=8083 --logging.file.name=logs\mall-order.log"

echo [3/3] waiting for 8083 to listen ...
set "UP=0"
for /l %%i in (1,1,30) do (
    timeout /t 2 >nul
    for /f "tokens=5" %%p in ('netstat -ano ^| findstr /c:"LISTENING" ^| findstr /c:":8083 "') do (
        if "!UP!"=="0" (
            echo       UP after %%i x 2s, pid=%%p
            set "UP=1"
        )
    )
    if "!UP!"=="1" goto :up
)
echo       [WARN] 8083 not listening after 60s
echo       check: type mall\mall-order\logs\mall-order.log
goto :done

:up
echo.
echo OK. next: confirm the limit actually took effect
echo    findstr /i "rate-limit" mall\mall-order\logs\mall-order.log
echo    curl -s http://localhost:8083/actuator/env ^| findstr /i "MALL_FLASH"

:done
endlocal
