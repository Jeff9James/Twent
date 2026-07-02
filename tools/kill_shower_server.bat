@echo off
setlocal ENABLEDELAYEDEXPANSION

rem === 0. check adb yesnoavailable ===
adb version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] adb not found in PATH.
    echo install Android Platform Tools  adb  PATH environmentvariables。
    exit /b 1
)

rem === 1. indeviceup Shower server into ===
echo [INFO] Killing Shower server process on device...
adb shell "pkill -f com.ai.assistance.shower.Main >/dev/null 2>&1 || true"
if errorlevel 1 (
    echo [ERROR] nonesend kill command，confirmdeviceconnectedauthorizedebug。
    exit /b 1
)

echo [OK] alreadysend kill command，Shower server intoalreadyby（ifin）。

echo.
endlocal
