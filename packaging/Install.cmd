@echo off
rem Installs UNIQLO SCREENSAVER from this folder (see README.txt)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install-windows.ps1" %*
pause
