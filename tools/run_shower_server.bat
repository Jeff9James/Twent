@echo off
setlocal ENABLEDELAYEDEXPANSION

rem === 0. check adb yesnoavailable ===
adb version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] adb not found in PATH.
    echo install Android Platform Tools  adb  PATH environmentvariables。
    exit /b 1
)

rem === 1. to tools\shower compile Shower ===
set SCRIPT_DIR=%~dp0
cd /d "%SCRIPT_DIR%shower"

echo [1/4] Building Shower (assembleDebug)...
call gradlew.bat assembleDebug
if errorlevel 1 (
    echo [ERROR] Gradle build failed.
    exit /b 1
)

rem === 2. done APK ===
set APK_DIR=app\build\outputs\apk\debug
set APK_PATH=
for /f "delims=" %%F in ('dir /b "%APK_DIR%\*.apk" 2^>nul') do (
    set APK_PATH=%APK_DIR%\%%F
    goto :apk_found
)

echo [ERROR] notin %APK_DIR% downto APK file，checkbuildoutput。
exit /b 1

:apk_found
echo [INFO] using APK: %APK_PATH%

rem === 3. todevice /data/local/tmp for .jar ===
set REMOTE_DIR=/data/local/tmp
set REMOTE_JAR=shower-server.jar

echo [2/4] Pushing APK as %REMOTE_JAR% to %REMOTE_DIR% ...
adb push "%APK_PATH%" "%REMOTE_DIR%/%REMOTE_JAR%"
if errorlevel 1 (
    echo [ERROR] adb push failed，confirmdeviceconnectedauthorize。
    exit /b 1
)

rem === 4. using app_process in adb environmentmediumstart Shower server ===
set REMOTE_CLASSPATH=%REMOTE_DIR%/%REMOTE_JAR%

echo [3/4] Killing existing Shower server (if any) ...
adb shell "pkill -f com.ai.assistance.shower.Main >/dev/null 2>&1 || true"

echo [4/4] Starting Shower server via app_process ...
rem and scrcpy similar：CLASSPATH=/data/local/tmp/shower-server.jar app_process / com.ai.assistance.shower.Main
echo adb shell "CLASSPATH=%REMOTE_CLASSPATH% app_process / com.ai.assistance.shower.Main &"
adb shell "CLASSPATH=%REMOTE_CLASSPATH% app_process / com.ai.assistance.shower.Main &"
if errorlevel 1 (
    echo [ERROR] nonevia app_process start Shower server。
    exit /b 1
)

echo [4/4] Shower server alreadyindevicebackstart（noneerrorinformation）。
echo nowincanwithfromup ws://<device>:8986 ，sende.g.:

echo   CREATE_DISPLAY 1080 1920 320

echo oraftersend:

echo   STOP

echo testcreateanddestroy。

echo.
echo needwantstopthisinto，caninupthrough WebSocket  STOP orusing:
echo   adb shell pkill -f com.ai.assistance.shower.Main

echo.
endlocal
