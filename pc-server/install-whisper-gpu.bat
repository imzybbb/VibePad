@echo off
chcp 65001 >nul
cd /d "%~dp0"

if not exist ".venv" (
    echo Creating Python virtual environment...
    python -m venv .venv
)

call .venv\Scripts\activate.bat
echo Installing base dependencies...
pip install -q -r requirements.txt
echo Installing Faster-Whisper + CUDA 12 / cuDNN 9 runtime wheels...
pip install -r requirements-gpu.txt
echo.
echo Done! Start server.py and switch PC ASR engine to "Whisper v3-Turbo" in VibePad Settings.
pause
