@echo off
rem Meeting AI one-click launcher (Windows)
rem Usage: start.bat [start^|stop^|restart^|status^|logs]
chcp 65001 >nul
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start.ps1" %*
set "CODE=%ERRORLEVEL%"
if not "%CODE%"=="0" pause
exit /b %CODE%
