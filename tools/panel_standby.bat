@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0panel_standby.ps1" %*
pause
