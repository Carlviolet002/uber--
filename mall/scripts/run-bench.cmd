@echo off
chcp 936 >nul
setlocal enabledelayedexpansion

REM ==================== 配置区 ====================
set "JMETER_BIN=F:\WinData\TestTool\apache-jmeter-5.6.3\bin\"
set "JMX=%~dp0bench.jmx"
set "OUT=%~dp0bench-reports"

REM JMeter 跑在 Java 21 上，指定 UTF-8 避免中文路径 / 报告乱码
set "JVM_ARGS=-Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8"

REM 时间戳（用于每次生成独立报告目录，避免 -o 目录非空报错）
set "STAMP=%date:~0,4%%date:~5,2%%date:~8,2%_%time:~0,2%%time:~3,2%%time:~6,2%"
set "STAMP=%STAMP: =0%"

REM ==================== 参数解析 ====================
if /i "%~1"=="--help" goto HELP
if /i "%~1"=="-h" goto HELP
if /i "%~1"=="--ramp" goto RAMP

set "THREADS=%~1"
set "RAMP=%~2"
set "DURATION=%~3"
set "STRICT=%~4"
set "ITEMID=%~5"
if "%THREADS%"=="" set "THREADS=50"
if "%RAMP%"=="" set "RAMP=10"
if "%DURATION%"=="" set "DURATION=30"
if "%STRICT%"=="" set "STRICT=0"
if "%ITEMID%"=="" set "ITEMID=12"

set "RUN_DIR=%OUT%\r%STAMP%"
if not exist "%RUN_DIR%" mkdir "%RUN_DIR%"

echo ============================================================
echo  mall 压测 [单次模式]
echo  并发=%THREADS%  Ramp-up=%RAMP%s  时长=%DURATION%s  秒杀项=%ITEMID%  严格模式=%STRICT%
echo  目标=http://localhost:8080  （确认 WSL 服务已启动）
echo  脚本=%JMX%
echo ============================================================
echo.

call "%JMETER_BIN%\jmeter.bat" -n -t "%JMX%" -Jthreads=%THREADS% -Jramp=%RAMP% -Jduration=%DURATION% -Jstrict=%STRICT% -JitemId=%ITEMID% -l "%RUN_DIR%\result.jtl" -e -o "%RUN_DIR%\report"

echo.
echo 压测结束。报告: %RUN_DIR%\report\index.html
start "" "%RUN_DIR%\report\index.html"
goto END

REM ==================== 梯度加压模式 ====================
:RAMP
set "RRAMP=%~2"
set "RDUR=%~3"
if "%RRAMP%"=="" set "RRAMP=10"
if "%RDUR%"=="" set "RDUR=30"

echo ============================================================
echo  mall 压测 [梯度模式]
echo  并发档位: 10 -^> 50 -^> 100 -^> 200 -^> 500
echo  每档 Ramp-up=%RRAMP%s  时长=%RDUR%s
echo  目标=http://localhost:8080
echo ============================================================

for %%T in (10 50 100 200 500) do (
  set "RUN_DIR=%OUT%\r%STAMP%_%%T"
  if not exist "!RUN_DIR!" mkdir "!RUN_DIR!"
  echo.
  echo ===== 并发 %%T 开始 =====
  call "%JMETER_BIN%\jmeter.bat" -n -t "%JMX%" -Jthreads=%%T -Jramp=%RRAMP% -Jduration=%RDUR% -Jstrict=%STRICT% -JitemId=%ITEMID% -l "!RUN_DIR!\result.jtl" -e -o "!RUN_DIR!\report"
  echo ===== 并发 %%T 结束: !RUN_DIR!\report\index.html =====
)
echo.
echo 梯度压测完成。各档报告目录: %OUT%\r%STAMP%_*
start "" "%OUT%"
goto END

REM ==================== 帮助 ====================
:HELP
echo.
echo 用法:
echo   run-bench.cmd                  默认 50并发 / Ramp 10s / 时长 30s / 宽松 / item12
echo   run-bench.cmd 100 10 60        自定义 并发 / Ramp-up / 时长
echo   run-bench.cmd 100 10 60 1      第4参数=1 开启严格模式(轮询确认落单,会污染RT)
echo   run-bench.cmd 100 10 60 0 11   第5参数=秒杀项ID,默认12(item12无限购)
echo   run-bench.cmd --ramp           梯度加压 10/50/100/200/500，每档 30s
echo   run-bench.cmd --ramp 10 60     梯度加压，每档 Ramp 10s / 时长 60s
echo.
echo 前提:
echo   1. WSL 服务已启动，localhost:8080 可访问（curl http://localhost:8080/actuator/health）
echo   2. 秒杀默认 item12(活动5进行中/per_limit=1000万/库存999万),单用户可连抢
echo   3. 先宽松(STRICT=0)测真实吞吐,再严格(STRICT=1)验证落单正确性,两套数据分开
echo   4. 跑 B/C 前确认 real 库数据可重置(order/秒杀会真实落单)
echo.

:END
endlocal
