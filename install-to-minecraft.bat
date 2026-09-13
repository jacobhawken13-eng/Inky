@echo off
rem Double-click to build Inky Client and install it into .minecraft\mods.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install-to-minecraft.ps1" %*
echo.
pause
