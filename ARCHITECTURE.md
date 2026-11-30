# Lumina Motion — Architecture

A **live wallpaper** app (Jetpack Compose) that lists the **videos stored on the
phone itself** and lets you set any of them as an animated background. Built with
**MVVM + Clean Architecture**: layers with a single responsibility and
dependencies that always point inward (UI → domain ← data).

## App flow

1. **Splash** shows the branded presentation while the video list and the first
   thumbnails load in the background.
2. **On first launch** the app requests video access (`READ_MEDIA_VIDEO` on
   Android 13+, `READ_EXTERNAL_STORAGE` on earlier versions).
3. **Home** shows a grid of the device's videos (thumbnails from the system's
   MediaStore cache).
4. Tapping one opens **Preview** full-screen (play/pause, audio, scale to fit,
   double-tap option) → **Set as wallpaper** saves a private copy plus a
   first-frame poster and opens the system picker.

## Layers

```
com.jotadev27.luminamotion
├── LuminaApp.kt            Application + DI root + ImageLoader (video decoder)
├── MainActivity.kt         Hosts the NavGraph inside the theme
├── di/                     AppContainer (manual DI, ready to migrate to Hilt)
├── core/
│   ├── theme/              Design system: Color, Type (Inter), Dimens, Theme
│   ├── ui/                 VideoPlayer (ExoPlayer)
│   ├── media/              VideoThumbnail (Coil fetcher over MediaStore thumbnails)
│   └── wallpaper/          VideoWallpaperService (ExoPlayer) + LiveWallpaperLauncher
├── domain/                 Pure Kotlin, NO Android dependencies
│   ├── model/              DeviceVideo
│   ├── repository/         VideoRepository, SelectedWallpaperRepository (the "seam")
│   └── usecase/            GetDeviceVideosUseCase, ApplyWallpaperUseCase
├── data/
│   ├── local/              DeviceVideoDataSource (MediaStore)
│   └── repository/         VideoRepositoryImpl + SelectedWallpaperRepositoryImpl
└── presentation/
    ├── navigation/         Routes + NavGraph (single source of truth for navigation)
    ├── home/               HomeScreen (permission gate) + ViewModel + UiState + components/
    └── preview/            WallpaperPreviewScreen + ViewModel + UiState
```

## Rules

- **Unidirectional data flow (UDF):** the `ViewModel` exposes an immutable
  `StateFlow<UiState>`; the Composable renders it and emits events upward.
- **Stateless screens:** each screen has a `*Route` (permissions + ViewModel) and
  a pure `*Screen` that only receives `UiState` + lambdas.
- **The domain knows nothing about Android.** Replacing MediaStore with another
  source only affects `data/` (the `VideoRepository` interface does not change).
- **Responsive:** phones use a 3-column grid, wide screens `GridCells.Adaptive(150.dp)`; the preview
  moves its settings into a side panel on tablets/landscape (
  tablet/landscape → more).

## Videos and live wallpaper

- **Thumbnails:** a Coil fetcher asks MediaStore for the system's cached
  thumbnail (`loadThumbnail`), memory-cached by URI — no frame decoding while
  scrolling.
- **Preview:** `VideoPlayer` renders ExoPlayer on a plain `TextureView` (no
  `PlayerView`/SurfaceView: no hidden controller inflation, no black hole while
  the surface is created). The thumbnail is read from Coil's memory cache on the
  first frame and stays on top until the first video frame. The player is only
  created once the screen is RESUMED; screens switch without animation.
- **Splash:** shows the branded presentation ("DESIGN BY jotadev27") and, during
  it, prefetches the video list and the first thumbnails so Home opens filled.
- **Apply:** `ApplyWallpaperUseCase` → `WallpaperAssetRepositoryImpl` copies the
  video into **device-protected private storage**, saves a **poster JPEG of the
  first frame**, stores the selection, deletes old files and opens the system
  "Set wallpaper" screen. The wallpaper survives reboots and the original being
  deleted; only uninstalling or "Clear storage" removes it.
- **VideoWallpaperService** (`directBootAware`): draws the poster with a one-shot
  EGL context (`PosterRenderer`; EGL disconnects from the surface so the decoder
  can attach afterwards). The ExoPlayer exists only while visible: hidden →
  pause, then release after 2.5 s and draw the poster; visible → restart from the
  poster frame. Audio track disabled when muted, small buffers, optional poster-only
  in battery saver, touch events only when double-tap is enabled.

## Design tokens — `core/theme/`

- Neutral warm near-black surfaces (`#0E0E0F` → `#38383C`), off-white text and
  primary buttons (`#EDEBE7`), one semantic status color. No neon/gradients.
- One font: **Inter** (variable TTF, OFL), weight pinned via the `wght` axis.

## Building from an exFAT/external disk on macOS

macOS writes `._*` AppleDouble files there, which break the resource merger
("`._drawable` is not a directory") and git. The root `build.gradle.kts` therefore
puts build outputs in `~/.gradle-builds/LuminaMotion/` when the project lives
under `/Volumes/`. `._*` is git-ignored; `dot_clean -m .` removes stray ones.

## How to grow it

- **DI:** migrate `AppContainer` to Hilt (the ViewModels do not change, only
  their factory).
- **Screen selection:** let the user choose between home / lock screen (the OS
  intent already allows it after applying).
- **Tests:** use cases and ViewModels are JVM-testable (no Android).
