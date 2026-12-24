<div align="center">

<img src="app/src/main/ic_launcher-playstore.png" alt="Lumina Motion icon" width="112" />

# Lumina Motion

**Turn the videos on your phone into live wallpapers.**

Simple, offline and easy on the battery.

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Media3-ExoPlayer-FF6F00)
![License](https://img.shields.io/badge/license-All%20rights%20reserved-lightgrey)

</div>

<!--
  Demo video — upload the MP4 through the GitHub web editor (drag it into this
  file) and paste the generated link between the tags below:

<div align="center">
  <video src="PASTE-VIDEO-LINK-HERE" width="320" controls muted loop></video>
</div>
-->

---

## About

Lumina Motion lists the videos already stored on your device, lets you preview
any of them full-screen and sets it as your home and lock screen wallpaper in a
couple of taps.

It works completely offline: there is no internet permission, no account and no
analytics. Your videos are only read on the device.

## Features

- **Your own videos** — a fast grid of the videos on your device, with
  thumbnails served from the system cache so scrolling stays smooth.
- **Full-screen preview** — the video plays right away; choose:
  - **Enable audio**
  - **Scale to fit** (on by default) — stretch the whole video to the screen:
    nothing is cut and there are no black bars, not even in horizontal clips
    that were saved as vertical videos with the bars included
  - **Double-tap to pause/resume** — directly on the home screen
- **Set it in one tap** — *Set as wallpaper* opens the system screen right away,
  and once it's applied you're back in your video list. Change your mind and
  press back, and your current wallpaper stays as it was.
- **Home, lock screen or both** — on Android 14 and later each screen can have
  its own video.
- **It keeps playing** — going back to the home screen continues at once, with no
  frozen moment. It only pauses when you double-tap (if that option is on).
- **Sound that knows its place** — if you enable it, it plays on your home screen
  and goes quiet while an app is open.
- **Never a black screen** — like Wallpaper Engine, the video's first frame is
  kept as a still image and shown until the video is ready, e.g. right after a
  reboot.
- **Survives reboots** — the app keeps its own private copy of the video, so the
  wallpaper stays after restarting the phone or deleting the original from the
  gallery. Only uninstalling the app or clearing its storage removes it.
- **Light on any phone** — small memory and CPU footprint, so it stays smooth
  on budget devices too.
- **Phones and tablets** — adaptive grid, a side panel for the options on
  tablets and in landscape, and the preview keeps playing when you rotate.

## Battery

A live wallpaper runs all day, so it is built to do as little work as possible:

| What | How |
| --- | --- |
| Video hidden (screen off, an app on top) | Nothing is decoded (0% CPU). The idle decoder stays ready for an instant return, and is released when the screen turns off or memory runs low. |
| Sound off | The audio track is not decoded at all, not just muted. |
| Buffers | Small playback buffers — the file is local, there is nothing to prefetch. |
| Touch input | Requested from the launcher only when double-tap is enabled. |

## Tech stack

| Area | Choice |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Architecture | MVVM + Clean Architecture (pure-Kotlin domain layer) |
| Dependency injection | Manual `AppContainer` |
| Playback | Media3 ExoPlayer — `TextureView` in the app, an OpenGL renderer in the wallpaper |
| Images | Coil |
| Startup | Baseline profile + ProfileInstaller |

## Project structure

```
com.jotadev27.luminamotion
├── core/
│   ├── media/         Thumbnail loading from the MediaStore cache
│   ├── theme/         Colors, typography, spacing
│   ├── ui/            VideoPlayer
│   └── wallpaper/     VideoWallpaperService, WallpaperRenderer (OpenGL), launcher
├── data/              MediaStore source, private wallpaper storage, repositories
├── domain/            Models, repository contracts, use cases (no Android code)
├── di/                AppContainer — the single composition root
└── presentation/      Splash, Home and Preview screens, navigation
```

See [ARCHITECTURE.md](ARCHITECTURE.md) for how the layers and the wallpaper
service fit together.

## Build

Requirements: Android Studio (latest stable) and Android SDK 36. Minimum
supported device: Android 8.0 (API 26).

```bash
# Debug build
./gradlew :app:assembleDebug

# Release build (R8 minification and resource shrinking)
./gradlew :app:assembleRelease
```

> [!TIP]
> To judge performance on a phone, run the **`benchmark`** variant, the default
> one in Android Studio (*Build Variants*). It is optimized like a release build
> but installs straight from the IDE. Debug builds of Jetpack Compose are several
> times slower, especially on low-end phones.

> [!NOTE]
> On macOS, when the project lives on an external drive (`/Volumes/...`), build
> outputs are written to `~/.gradle-builds/LuminaMotion/` instead, because
> exFAT drives get `._*` metadata files that break the Android resource merger.

## Permissions

| Permission | Why |
| --- | --- |
| `READ_MEDIA_VIDEO` (Android 13+) | List the videos on the device |
| `READ_EXTERNAL_STORAGE` (Android 12 and below) | Same, on older versions |

No network permission of any kind is requested, and Android backups are
turned off for the app, so your videos are never copied to the cloud or to
another phone. Nothing leaves the device.

## License

Released under a **proprietary license — all rights reserved**. You may view the
source, but copying, modifying, redistributing or publishing it requires written
authorization. See [LICENSE](LICENSE) for the full terms. The bundled Inter font
keeps its own SIL Open Font License.

<div align="center">

<br />

Designed and developed by **[jotadev27](https://github.com/jotadev27)**

</div>
