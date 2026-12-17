@echo off
REM =========================================================================
REM  Start nginx for mall CDN / WS proxy on port 8086
REM
REM  Usage:
REM    start-nginx.cmd          start
REM    start-nginx.cmd stop     stop
REM    start-nginx.cmd reload   reload config
REM    start-nginx.cmd test     only validate config, do not start
REM
REM  🔴 nginx 1.20.2 (ANSI build) CANNOT open Chinese paths (CreateFile 1113).
REM     Use ASCII directory junctions (created on first run):
REM       F:\mall-nginx-cfg -> F:\WinData\毕设qoder\config\nginx
REM       F:\mall-h5-dist   -> F:\WinData\毕设qoder\mall\mall-h5\dist
REM
REM  🔴 TWO cmd traps avoided here:
REM     1) variable is named NGINX_EXE, NOT NGINX - nginx itself uses the NGINX
REM        env var for inherited sockets; setting it breaks startup.
REM     2) prefix uses FORWARD slashes ending in "/" - a trailing backslash
REM        inside quotes ("...\") escapes the quote and corrupts the argument.
REM =========================================================================
setlocal EnableExtensions
chcp 65001 >nul

set "REALCFG=%~dp0"
set "PREFIX=F:/mall-nginx-cfg/"
set "JUNCTION_CFG=F:\mall-nginx-cfg"
set "JUNCTION_H5=F:\mall-h5-dist"
set "CONF=mall-flash-cdn.conf"
set "ACTION=%~1"
if "%ACTION%"=="" set "ACTION=start"

REM ---------- 1) locate nginx.exe ----------
set "NGINX_EXE="
for /f "delims=" %%i in ('where nginx 2^>nul') do if not defined NGINX_EXE set "NGINX_EXE=%%i"
if not defined NGINX_EXE (
    for %%p in ("F:\WinData\LearningProject\nginx-1.20.2\nginx.exe" "C:\nginx\nginx.exe" "C:\nginx-1.25.3\nginx.exe" "F:\nginx\nginx.exe" "D:\nginx\nginx.exe") do (
        if exist %%~p if not defined NGINX_EXE set "NGINX_EXE=%%~p"
    )
)
if not defined NGINX_EXE (
    echo [FAIL] nginx.exe not found. Put it on PATH or in a known dir.
    goto :abort
)
echo [OK]   nginx: %NGINX_EXE%
for %%i in ("%NGINX_EXE%") do set "NGINX_ROOT=%%~dpi"

REM ---------- 2) ensure ASCII junctions ----------
if not exist "%JUNCTION_CFG%" (
    mklink /J "%JUNCTION_CFG%" "%REALCFG:~0,-1%" >nul 2>&1
    if errorlevel 1 ( echo [FAIL] cannot create junction %JUNCTION_CFG% & goto :abort )
    echo [OK]   junction created: %JUNCTION_CFG%
)
if not exist "%JUNCTION_H5%" (
    mklink /J "%JUNCTION_H5%" "%REALCFG%..\mall-h5\dist" >nul 2>&1
    if errorlevel 1 ( echo [WARN] cannot create junction %JUNCTION_H5% & goto :abort )
    echo [OK]   junction created: %JUNCTION_H5%
)

REM ---------- 3) mime.types + required dirs ----------
if not exist "%PREFIX%mime.types" (
    if exist "%NGINX_ROOT%conf\mime.types" (
        copy /y "%NGINX_ROOT%conf\mime.types" "%JUNCTION_CFG%\mime.types" >nul
        echo [OK]   mime.types copied
    ) else (
        echo [WARN] mime.types not found near nginx.exe
    )
)
for %%d in (logs cache temp\client_body_temp temp\proxy_temp temp\fastcgi_temp temp\uwsgi_temp temp\scgi_temp) do (
    if not exist "%JUNCTION_CFG%\%%d" mkdir "%JUNCTION_CFG%\%%d"
)

REM ---------- 4) validate ----------
"%NGINX_EXE%" -t -p "%PREFIX%" -c "%CONF%"
if errorlevel 1 (
    echo [FAIL] nginx config test failed
    goto :abort
)
echo [OK]   config valid

if /i "%ACTION%"=="test" goto :done

REM ---------- 5) start / reload / stop ----------
if /i "%ACTION%"=="stop" goto :stop
if /i "%ACTION%"=="reload" goto :reload

"%NGINX_EXE%" -p "%PREFIX%" -c "%CONF%"
if errorlevel 1 (
    echo [FAIL] nginx failed to start, check %JUNCTION_CFG%\logs\error.log
    goto :abort
)
echo [OK]   nginx started on http://localhost:8086
echo.
echo  verify cache:
echo    curl -I "http://localhost:8086/api/flash/menu?activityId=1"
echo    first: MISS   second: HIT   (X-Cache-Status header)
echo  SPA: curl -I http://localhost:8086/
echo  WS:  ws://localhost:8086/ws/flash?token=^<jwt^>
goto :done

:reload
"%NGINX_EXE%" -p "%PREFIX%" -c "%CONF%" -s reload
if errorlevel 1 echo [FAIL] reload failed & goto :abort
echo [OK]   config reloaded
goto :done

:stop
"%NGINX_EXE%" -p "%PREFIX%" -c "%CONF%" -s stop
if errorlevel 1 echo [WARN] nginx may not be running
echo [OK]   stop signal sent
goto :done

:abort
echo.
REM when called from start-real.cmd, do not block the whole one-click flow
if not "%NGINX_NO_PAUSE%"=="1" pause
endlocal
exit /b 1

:done
endlocal
exit /b 0
