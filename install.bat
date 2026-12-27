@echo off
setlocal EnableExtensions

title WearOSMediaPlayer Installer

set "SCRIPT_DIR=%~dp0"
set "APK=%~1"
set "DEVICE=%~2"
set "PACKAGE=io.github.rahyan.simpmusicwear.dev"

if not defined APK set "APK=%SCRIPT_DIR%wearApp\build\outputs\apk\debug\wearApp-debug.apk"
if not exist "%APK%" (
    echo [ERROR] APK not found:
    echo         "%APK%"
    echo.
    echo Usage: install.bat [path-to-apk] [device-serial]
    echo Build it first with: gradlew.bat :wearApp:assembleDebug
    exit /b 1
)

rem Read the ADB executable configured by Pixel Watch Podcast Manager.
set "ADB="
set "SETTINGS=%LOCALAPPDATA%\PixelWatchPodcastManager\settings.json"
if exist "%SETTINGS%" (
    for /f "usebackq delims=" %%A in (`powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$s=Get-Content -Raw -LiteralPath '%SETTINGS%' | ConvertFrom-Json; if ($s.AdbPath) { [string]$s.AdbPath }"`) do (
        set "ADB=%%A"
    )
)

rem Fallback to Podcast Manager's bundled platform-tools.
if not defined ADB set "ADB=%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools\adb.exe"

rem Fallback to the previously configured standalone platform-tools location.
if not exist "%ADB%" set "ADB=C:\Users\Admin\Music\Watch Podcasts\platform-tools-latest-windows\adb.exe"

if not exist "%ADB%" (
    echo [ERROR] Could not find adb.exe.
    echo Configure AdbPath in:
    echo "%SETTINGS%"
    echo.
    echo Or install platform-tools in:
    echo "%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools"
    exit /b 1
)

echo Using ADB: "%ADB%"
echo APK: "%APK%"
echo.

"%ADB%" start-server
if errorlevel 1 (
    echo [ERROR] Could not start ADB.
    exit /b 1
)

if defined DEVICE (
    set "ADB_TARGET=-s %DEVICE%"
) else (
    set "ADB_TARGET="
)

echo Connected devices:
"%ADB%" devices
echo.

if defined DEVICE (
    "%ADB%" -s "%DEVICE%" install -r "%APK%"
) else (
    "%ADB%" install -r "%APK%"
)

if errorlevel 1 (
    echo.
    echo [ERROR] Installation failed.
    echo If multiple devices are connected, rerun with the watch serial:
    echo install.bat "%APK%" DEVICE_SERIAL
    exit /b 1
)

echo.
echo Launching WearOSMediaPlayer...
if defined DEVICE (
    "%ADB%" -s "%DEVICE%" shell monkey -p "%PACKAGE%" 1
) else (
    "%ADB%" shell monkey -p "%PACKAGE%" 1
)

echo.
echo Installation complete.
exit /b 0
