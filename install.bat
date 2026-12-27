@echo off
setlocal EnableExtensions EnableDelayedExpansion

title WearOSMediaPlayer APK Installer

set "SCRIPT_DIR=%~dp0"
set "APK=%~1"
set "DEVICE=%~2"

rem When no APK is supplied, use the only APK beside this script (the ZIP layout).
if not defined APK (
    set "APK_COUNT=0"
    for %%F in ("%SCRIPT_DIR%*.apk") do if exist "%%~fF" (
        set /a APK_COUNT+=1
        set "APK=%%~fF"
    )
    if not "!APK_COUNT!"=="1" (
        echo [ERROR] Expected exactly one APK beside install.bat, found !APK_COUNT!.
        echo Usage: install.bat [path-to-apk] [device-serial]
        exit /b 1
    )
)

if not exist "%APK%" (
    echo [ERROR] APK not found: "%APK%"
    echo Usage: install.bat [path-to-apk] [device-serial]
    exit /b 1
)

rem Read the ADB executable configured by Pixel Watch Podcast Manager.
set "ADB="
set "SETTINGS=%LOCALAPPDATA%\PixelWatchPodcastManager\settings.json"
if exist "%SETTINGS%" (
    for /f "usebackq delims=" %%A in (`powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "$s=Get-Content -Raw -LiteralPath '%SETTINGS%' | ConvertFrom-Json; if ($s.AdbPath) { [string]$s.AdbPath }"`) do set "ADB=%%A"
)

rem Fallback to Podcast Manager's bundled platform-tools.
if not defined ADB set "ADB=%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools\adb.exe"

rem Fallback to the previously configured standalone platform-tools location.
if not exist "%ADB%" set "ADB=C:\Users\Admin\Music\Watch Podcasts\platform-tools-latest-windows\adb.exe"

if not exist "%ADB%" (
    echo [ERROR] Could not find adb.exe.
    echo Configure AdbPath in "%SETTINGS%" or install platform-tools in:
    echo "%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools"
    exit /b 1
)

echo Using ADB: "%ADB%"
echo Installing: "%APK%"
echo.
"%ADB%" start-server
if errorlevel 1 (
    echo [ERROR] Could not start ADB.
    exit /b 1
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
    echo [ERROR] Installation failed. If multiple devices are connected, use:
    echo install.bat "%APK%" DEVICE_SERIAL
    exit /b 1
)

echo.
echo Installation complete.
exit /b 0
