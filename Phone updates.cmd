@echo off
setlocal
cd /d "%~dp0"
python.exe "tools\phone_updates.py"
echo.
pause
