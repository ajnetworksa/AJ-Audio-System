@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0zigbee_z2m.ps1" %*
pause
