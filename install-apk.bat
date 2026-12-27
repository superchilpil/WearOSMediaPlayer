@echo off
setlocal EnableExtensions

set "PACKAGE=com.jtg.wearosmediaplayer"
set "APK=%~1"
if not defined APK if exist "%~dp0app-debug.apk" set "APK=%~dp0app-debug.apk"
if not defined APK set "APK=%~dp0app\build\outputs\apk\debug\app-debug.apk"
if not exist "%APK%" (
    set "APK="
    for /r "%~dp0" %%F in (app-debug.apk) do if not defined APK set "APK=%%F"
)
if not defined APK (
    echo ERROR: app-debug.apk was not found.
    echo Build first with: gradle :app:assembleDebug
    echo Or download the test workflow artifact into this folder.
    echo Pass an APK path: install-apk.bat "C:\path\to\app-debug.apk"
    exit /b 1
)

rem Read the same ADB override used by Pixel Watch Podcast Manager.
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
"%ADB%" -s "%SERIAL%" install -r "%APK%"
if errorlevel 1 (
    echo ERROR: APK installation failed.
    exit /b 1
)
echo Launching WearOSMediaPlayer...
"%ADB%" -s "%SERIAL%" shell monkey -p %PACKAGE% 1
echo Install complete.
exit /b 0
