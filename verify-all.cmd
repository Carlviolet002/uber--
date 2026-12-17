@echo off
chcp 65001 >nul
node "%~dp0mall\scripts\verify-all.mjs" %*
exit /b %errorlevel%
