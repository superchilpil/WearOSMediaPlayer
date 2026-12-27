# Podcasts for Wear OS

A focused local audio player for podcast episodes downloaded by **Pixel Watch Podcast Manager**.

## What it does

- Scans audio files under `/Music/Podcasts/`, including playlist subfolders.
- Plays local episodes with a Media3 background playback service and queue.
- Remembers the queue and current playback position across restarts.
- Displays embedded artwork and Podcast Manager sidecar thumbnails/metadata.
- Supports local playlists, swipe-to-skip gestures with haptic feedback, and user-confirmed file deletion.
- Reports watch storage availability.

Podcast Manager is responsible for finding and downloading episodes. This app is only the watch-side playback experience.

## What it deliberately does not include

No YouTube/YouTube Music, streaming, accounts, online discovery, RSS subscriptions, podcast downloads, phone-to-watch transfer, offline sync engine, equalizer, or sleep timer.

## Podcast Manager integration

The player scans:

```
/sdcard/Music/Podcasts/
```

Playlist folders beneath `Podcasts` are retained as library groupings. To display the episode metadata and thumbnails created by Podcast Manager, select the `Music/Podcasts` folder once when prompted. The player then reads the hidden sidecar folders:

```
Music/Podcasts/.wearosmediaplayer/episodes/
Music/Podcasts/.wearosmediaplayer/thumbnails/
```

Audio access and the sidecar folder grant are separate Android permissions. The player reads the version-1 manifest written by Podcast Manager (`videoId`, `title`, `channelName`, nested `playlist.title`, `thumbnail`, and `audioFile`). It matches by the YouTube ID embedded in the audio filename, with a filename fallback, and loads thumbnails from the sidecar package's `thumbnails` folder.

## Build and install

Requires JDK 21 and Android SDK 36.

```powershell
./gradlew :wearApp:testDebugUnitTest :wearApp:lintDebug :wearApp:assembleDebug
```

The debug APK is produced at:

```
wearApp/build/outputs/apk/debug/wearApp-debug.apk
```

On Windows, extract the `Podcasts-watch-debug` artifact from GitHub Actions and run `install.bat` with ADB connected to the Pixel Watch.

## Status

The clean player build passes CI unit-test, lint, APK assembly, and packaging checks. Physical Pixel Watch playback, artwork matching, gestures, and deletion still require device validation.

## License

This repository retains the upstream GPL-3.0 license and applicable notices. Third-party APKs are used only as behavioral references; proprietary code and assets are not copied.
