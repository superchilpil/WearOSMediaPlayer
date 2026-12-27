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
Initial repository bootstrap. The implementation will be added in staged commits, starting with the Wear OS application shell and CI build.

MediaStore only discovers audio indexed by Android. Additional folders require a user-granted SAF URI; unrestricted filesystem access is not assumed.

## Build
Requires JDK 17, Android SDK platform 35, and Gradle.

```powershell
gradle :app:assembleDebug
```

GitHub Actions will publish a debug APK artifact on pushes, pull requests, and manual dispatch.

Application ID: `com.jtg.wearosmediaplayer`
