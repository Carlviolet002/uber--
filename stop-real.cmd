@echo off
chcp 65001 >nul
powershell.exe -NoProfile -File "%~dp0mall\qa\stop-local.ps1"
exit /b %errorlevel%
