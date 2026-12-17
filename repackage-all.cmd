@echo off
REM =========================================================================
REM Re-package ALL mall services in one shot (offline, skip tests).
REM
REM Modules: parent + common + gateway/user/shop/order/dispatch/chat (8 in reactor)
REM Command: mvn -o clean package -DskipTests -pl <6 services> -am
REM
REM IMPORTANT (jar lock): any running java -jar service holds its target jar,
REM which makes "mvn clean" fail (delete error / stale thin jar / no main manifest).
REM So this script STOPS all running mall java processes first.
REM NON-mall java processes (e.g. VSCode Java Language Server) are left untouched.
REM
REM Usage: double-click this file, or run:  repackage-all.cmd
REM =========================================================================

chcp 65001 >nul
set SERVER__PORT=
set JAVA_HOME=F:\WinData\vscode\jdk\java-21-openjdk-21.0.4.0.7-1.win.jdk.x86_64
set MAVEN=F:\WinData\vscode\maven3.9.9\apache-maven-3.9.9\bin\mvn.cmd
set REPO=F:/WinData/vscode/maven3.9.9/local-maven-repository
cd /d "F:\WinData\毕设qoder\mall"

REM =========================================================================
REM echo ==========================================
REM echo  [1/3] Stop running mall java processes (avoid jar lock)
REM echo ==========================================
REM powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -like '*mall-*' } | ForEach-Object { Write-Host ('  stopping PID ' + $_.ProcessId); Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }"
REM timeout /t 3 /nobreak >nul

echo.
echo ==========================================
echo  [2/3] Maven clean package (offline, skip tests)
echo ==========================================
call "%MAVEN%" -o clean package -DskipTests -pl mall-user,mall-shop,mall-order,mall-dispatch,mall-gateway,mall-chat -am -Dmaven.repo.local=%REPO%
if errorlevel 1 (
  echo.
  echo [ERROR] BUILD FAILED. Check the log above.
  pause
  exit /b 1
)

echo.
echo ==========================================
echo  [3/3] Built jars
echo ==========================================
for %%S in (mall-gateway mall-user mall-shop mall-order mall-dispatch mall-chat) do (
  echo --- %%S ---
  dir /b "%CD%\%%S\target\*.jar" 2>nul
)

echo.
echo DONE. All 8 reactor modules built.
echo Note: dispatch fat jar is the *-exec.jar (main jar is a thin stub).
echo Next: run start-real-with-chat.cmd to launch 6 services.
pause
