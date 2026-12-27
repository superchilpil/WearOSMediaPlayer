@echo off
setlocal EnableExtensions EnableDelayedExpansion
title WearOSMediaPlayer Installer

rem The debug build uses applicationIdSuffix = ".dev".
set "PACKAGE=com.superchilpil.podcastplayer.dev"
set "APK=%~1"
set "RESULT=1"
set "SCRIPT_DIR=%~dp0"
set "INSTALL_LOG=%TEMP%\wearosmediaplayer-install.log"

echo.
echo ==========================================
echo       WearOSMediaPlayer Installer
echo ==========================================
echo.

if not defined APK if exist "%SCRIPT_DIR%wearApp-debug.apk" set "APK=%SCRIPT_DIR%wearApp-debug.apk"
if not defined APK if exist "%SCRIPT_DIR%app-debug.apk" set "APK=%SCRIPT_DIR%app-debug.apk"

if not defined APK (
    set "APK_COUNT=0"
    for %%F in ("%SCRIPT_DIR%*.apk") do if exist "%%~fF" (
        set /a APK_COUNT+=1
        set "APK=%%~fF"
    )
    if not "!APK_COUNT!"=="1" set "APK="
)

if not defined APK (
    echo ERROR: Could not identify exactly one APK beside install.bat.
    echo Extract the complete testing artifact, or pass the APK path as argument 1.
    goto :finish
)

if not exist "%APK%" (
    echo ERROR: APK file not found: "%APK%"
    goto :finish
)

echo APK: "%APK%"
echo.

rem Read the ADB path saved by Pixel Watch Podcast Manager, if available.
set "ADB="
set "SETTINGS=%LOCALAPPDATA%\PixelWatchPodcastManager\settings.json"
if exist "%SETTINGS%" (
    set "PPM_SETTINGS=%SETTINGS%"
    for /f "usebackq delims=" %%A in (`powershell -NoProfile -ExecutionPolicy Bypass -Command "$s = Get-Content -Raw -LiteralPath $env:PPM_SETTINGS | ConvertFrom-Json; if ($s.AdbPath) { $s.AdbPath }"`) do set "ADB=%%A"
)

if not defined ADB set "ADB=%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools\adb.exe"
if not exist "%ADB%" (
    set "ADB="
    for /f "delims=" %%A in ('where adb 2^>nul') do if not defined ADB set "ADB=%%A"
)

if not defined ADB (
    echo ERROR: ADB could not be found.
    echo Set the ADB path in Pixel Watch Podcast Manager or add adb.exe to PATH.
    goto :finish
)

if not exist "%ADB%" (
    echo ERROR: ADB does not exist at "%ADB%"
    goto :finish
)

echo ADB: "%ADB%"
echo Starting ADB server...
"%ADB%" start-server
if errorlevel 1 (
    echo ERROR: Could not start the ADB server.
    goto :finish
)

set "SERIAL=%~2"
if not defined SERIAL (
    for /f "skip=1 tokens=1,2" %%D in ('"%ADB%" devices') do (
        if "%%E"=="device" (
            if defined SERIAL (
                echo ERROR: More than one authorized ADB device is connected.
                echo Disconnect the extra device or pass the watch serial as argument 2.
                goto :finish
            )
            set "SERIAL=%%D"
        )
    )
)

if not defined SERIAL (
    echo ERROR: No authorized ADB device was found.
    echo Check that Wireless debugging is enabled and the watch is paired.
    echo.
    "%ADB%" devices
    goto :finish
)

echo.
echo Installing to device: !SERIAL!
echo Package: %PACKAGE%
echo.
"%ADB%" -s "!SERIAL!" install -r -d "%APK%" > "%INSTALL_LOG%" 2>&1
type "%INSTALL_LOG%"
findstr /C:"Success" "%INSTALL_LOG%" >nul
if not errorlevel 1 goto :launch

findstr /C:"INSTALL_FAILED_UPDATE_INCOMPATIBLE" "%INSTALL_LOG%" >nul
if errorlevel 1 (
    echo.
    echo ERROR: ADB installation failed. The complete output is shown above.
    goto :finish
)

echo.
echo The installed app has a different signing certificate.
echo Removing the old app while attempting to retain its data...
"%ADB%" -s "!SERIAL!" uninstall -k %PACKAGE%
if errorlevel 1 (
    echo Could not retain app data; removing the old installation instead.
    "%ADB%" -s "!SERIAL!" uninstall %PACKAGE%
    if errorlevel 1 (
        echo ERROR: Could not remove the incompatible existing installation.
        goto :finish
    )
)

echo Installing the new APK...
"%ADB%" -s "!SERIAL!" install "%APK%"
if errorlevel 1 (
    echo ERROR: Installation failed after removing the old version.
    goto :finish
)

:launch
echo.
echo Launching WearOSMediaPlayer...
"%ADB%" -s "!SERIAL!" shell monkey -p %PACKAGE% 1
if errorlevel 1 (
    echo.
    echo ERROR: APK installation completed, but Android could not launch %PACKAGE%.
    echo Confirm the APK is the Wear OS debug build.
    goto :finish
)

echo.
echo SUCCESS: WearOSMediaPlayer was installed and launch was requested.
set "RESULT=0"
goto :finish

:finish
echo.
if "%RESULT%"=="0" (
    echo Installer finished successfully.
) else (
    echo Installer stopped because of an error. Read the message above.
)
echo.
pause
exit /b %RESULT%
