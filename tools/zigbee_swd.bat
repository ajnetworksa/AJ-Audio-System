@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0zigbee_swd.ps1" %*
pause
