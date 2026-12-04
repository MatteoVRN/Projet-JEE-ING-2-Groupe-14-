@echo off
rem Double-cliquer pour lancer le projet (voir lancer.ps1 pour les options).
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0lancer.ps1" %*
pause
