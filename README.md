# WearOSMediaPlayer

Standalone, offline-first audio player for Wear OS, with planned integration for [Pixel Watch Podcast Manager](https://github.com/superchilpil/Pixel-Watch-Podcast-Manager).

## Goals
- Play local audio independently of the Windows Podcast Manager.
- Discover indexed audio through Android MediaStore.
- Let users grant folder access (including Music/Podcasts) through Storage Access Framework.
- Preserve podcast folder/playlist organization and recognize Podcast Manager downloads.
- Read embedded metadata/artwork.
- Support background playback, Bluetooth controls, media controls, and rotary-crown volume with vibration feedback.

## Current status
The first playable Media3 implementation is in progress. The app now has a MediaSessionService-backed ExoPlayer, a MediaController connection, MediaStore track listing, queue playback, transport controls, rotary volume adjustment, and runtime audio permission handling. Podcast folder persistence and manifest ingestion are the next implementation steps. The APK is not yet verified; see GitHub Actions for the current build status.

MediaStore only discovers audio indexed by Android. Additional folders require a user-granted SAF URI; unrestricted filesystem access is not assumed.

## Build
Requires JDK 17, Android SDK platform 35, and Gradle.

```powershell
gradle :app:assembleDebug
```

GitHub Actions will publish a debug APK artifact on pushes, pull requests, and manual dispatch.

Application ID: `com.jtg.wearosmediaplayer`


## Windows watch testing

After building a debug APK, connect the watch over USB or wireless debugging and run:

```bat
install-apk.bat
```

The script reads `%LOCALAPPDATA%\\PixelWatchPodcastManager\\settings.json` and uses its `AdbPath` setting when present. If no override is configured, it uses the Podcast Manager managed-tools default:

`%LOCALAPPDATA%\\PixelWatchPodcastManager\\Tools\\platform-tools\\adb.exe`

You can pass a specific APK as the first argument and an ADB device serial as the second:

```bat
install-apk.bat "C:\\path\\to\\app-debug.apk" "192.168.1.50:5555"
```

The GitHub test workflow runs on a hosted Windows runner and cannot access the ADB installation or connected watch on your personal PC. Each successful test artifact now includes an `install-bundle` folder containing both `app-debug.apk` and `install-apk.bat`. Download and extract the artifact, open `install-bundle`, connect/authorize your watch with ADB, then double-click `install-apk.bat`. It uses the ADB path configured in Pixel Watch Podcast Manager when available, installs the APK, and launches the app. If more than one ADB device is connected, pass the watch serial as the second argument.

## Release signing setup

Android release APKs must be signed with a stable key so later releases can update an existing installation. Generate a keystore once and keep a secure backup:

```powershell
keytool -genkeypair -v -keystore wearos-release.jks -alias wearosmediaplayer -keyalg RSA -keysize 2048 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\\wearos-release.jks")) | Set-Clipboard
```

Add these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `ANDROID_SIGNING_KEY_BASE64` — the Base64 value copied above.
- `ANDROID_KEYSTORE_PASSWORD` — keystore password.
- `ANDROID_KEY_ALIAS` — `wearosmediaplayer` (if using the command above).
- `ANDROID_KEY_PASSWORD` — key password.

Do not commit the keystore or passwords. Keep the same key for every future release.
