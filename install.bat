@echo off
setlocal EnableExtensions EnableDelayedExpansion

set "PACKAGE=com.jtg.wearosmediaplayer"
set "APK=%~1"
if not defined APK if exist "%~dp0wearApp-debug.apk" set "APK=%~dp0wearApp-debug.apk"
if not defined APK if exist "%~dp0app-debug.apk" set "APK=%~dp0app-debug.apk"
if not defined APK (
    set "APK_COUNT=0"
    for %%F in ("%~dp0*.apk") do if exist "%%~fF" (
        set /a APK_COUNT+=1
        set "APK=%%~fF"
    )
    if not "!APK_COUNT!"=="1" set "APK="
)
if not defined APK (
    echo ERROR: Could not identify exactly one APK beside install.bat.
    echo Build first with: gradlew :wearApp:assembleDebug
    echo Or download and extract the test workflow artifact.
    echo Pass an APK path: install-apk.bat "C:\path\to\app-debug.apk"
    exit /b 1
)

set "ADB="
set "SETTINGS=%LOCALAPPDATA%\PixelWatchPodcastManager\settings.json"
if exist "%SETTINGS%" (
    for /f "delims=" %%A in ('powershell -NoProfile -ExecutionPolicy Bypass -Command "try { $s = Get-Content -Raw -LiteralPath '%SETTINGS%' | ConvertFrom-Json; if ($s.AdbPath) { Write-Output $s.AdbPath } } catch {}"') do set "ADB=%%A"
)
if not defined ADB set "ADB=%LOCALAPPDATA%\PixelWatchPodcastManager\Tools\platform-tools\adb.exe"
if not exist "%ADB%" (
    echo ERROR: ADB not found at "%ADB%"
    echo Check the ADB path in Podcast Manager or install its platform tools.
    exit /b 1
)

echo Using ADB: "%ADB%"
"%ADB%" start-server
if errorlevel 1 exit /b 1

set "SERIAL=%~2"
if not defined SERIAL (
    for /f "tokens=1,2" %%D in ('"%ADB%" devices') do (
        if "%%E"=="device" (
            if defined SERIAL (
                echo ERROR: More than one authorized ADB device is connected.
                echo Run "%ADB%" devices and pass the intended serial as argument 2.
                exit /b 1
            )
            set "SERIAL=%%D"
        )
    )
)
if not defined SERIAL (
    echo ERROR: No authorized ADB device found. Connect the watch and retry.
    "%ADB%" devices
    exit /b 1
)

echo Installing to %SERIAL%...
set "INSTALL_LOG=%TEMP%\wearosmediaplayer-install.log"
"%ADB%" -s "%SERIAL%" install -r -d "%APK%" > "%INSTALL_LOG%" 2>&1
if not errorlevel 1 goto launch

type "%INSTALL_LOG%"
findstr /C:"INSTALL_FAILED_UPDATE_INCOMPATIBLE" "%INSTALL_LOG%" >nul
if not errorlevel 1 goto signature_recovery
echo ERROR: APK installation failed. See the ADB output above.
exit /b 1

:signature_recovery
echo.
echo The installed app was signed with a different debug certificate.
echo Trying to preserve its app data while replacing the certificate...
"%ADB%" -s "%SERIAL%" uninstall -k %PACKAGE%
if errorlevel 1 (
    echo Could not preserve app data. Removing the old installation...
    "%ADB%" -s "%SERIAL%" uninstall %PACKAGE%
    if errorlevel 1 exit /b 1
)
"%ADB%" -s "%SERIAL%" install "%APK%"
if errorlevel 1 (
    echo Retained-data replacement failed. Reinstalling cleanly...
    "%ADB%" -s "%SERIAL%" uninstall %PACKAGE% >nul 2>&1
    "%ADB%" -s "%SERIAL%" install "%APK%"
    if errorlevel 1 (
        echo ERROR: APK installation failed after clean reinstall.
        exit /b 1
    )
)

:launch
echo Launching WearOSMediaPlayer...
"%ADB%" -s "%SERIAL%" shell monkey -p %PACKAGE% 1
echo Install complete.
exit /b 0
