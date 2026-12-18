@echo off
chcp 65001 >nul
cd /d "%~dp0"
if not exist "app\libs" mkdir "app\libs"
echo Downloading sherpa-onnx-2.0.4.aar for local Android Studio builds...
curl -fL -o "app\libs\sherpa-onnx.aar" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
echo Done.
pause
