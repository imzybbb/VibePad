@echo off
chcp 65001 >nul
cd /d "%~dp0"

set "VENVPY=..\.venv\Scripts\python.exe"
if exist "%VENVPY%" goto launch

echo [VibePad] 首次运行：正在创建虚拟环境并安装依赖（需要 Python 3.10+）...
where py >nul 2>nul
if %errorlevel%==0 (
  py -3 -m venv "..\.venv"
) else (
  python -m venv "..\.venv"
)
if not exist "%VENVPY%" (
  echo [VibePad] 找不到 Python，请先安装 Python 3.10+ 并在安装时勾选 "Add python.exe to PATH"
  pause
  exit /b 1
)
"%VENVPY%" -m pip install --upgrade pip
"%VENVPY%" -m pip install -r "..\requirements.txt" -r "requirements.txt"

:launch
start "" "..\.venv\Scripts\pythonw.exe" "%~dp0panel.py"
