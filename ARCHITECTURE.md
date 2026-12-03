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
4. Tapping one opens **Preview** full-screen (audio, scale to fit,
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

- **Video list:** kept in memory and re-queried only when a MediaStore
  `ContentObserver` reports a change, so returning to Home does no work.
- **Thumbnails:** a Coil fetcher asks MediaStore for the system's cached
  thumbnail (`loadThumbnail`) at the tile's real size, memory-cached by URI —
  no frame decoding while scrolling. One load at a time on low-RAM or 4-core
  phones, two otherwise.
- **Main thread stays free:** every ExoPlayer (preview and wallpaper) lives on
  its own thread inside `BackgroundVideoPlayer`. ExoPlayer blocks its calling
  thread while building, detaching a surface and releasing the decoder; doing
  that on the main thread froze taps and navigation, and the wallpaper shares
  the app's process.
- **Preview:** `VideoPlayer` shows the video on a plain `TextureView` (no
  `PlayerView`: no hidden controller inflation). The player is owned by
  `PreviewViewModel`, starts loading when the screen opens and survives
  rotation. There is no low-resolution placeholder: the video fades in (150 ms)
  on its first full-quality frame. Players are prepared paused and the clock
  only starts on the first rendered frame (no fast catch-up at start). The
  preview toggles sound by volume only, so it never stalls; taps don't pause
  it. Fill mode crops with a TextureView transform; "scale to fit" stretches
  the whole video to the screen. The video stays hidden until its first frame
  and its proportions are known, so framing never jumps. Screens switch
  without animation. Coil is tuned for low-end phones: one or two thumbnail
  loads at a time, a small memory cache, no disk cache, no cross-fade.
- **Splash:** shows the branded presentation ("DESIGN BY jotadev27") and, during
  it, prefetches the video list and the first thumbnails so Home opens filled.
- **Apply:** `ApplyWallpaperUseCase` first saves a selection that plays the
  gallery video and opens the system "Set wallpaper" screen at once. Then, in
  an app-wide scope, `WallpaperAssetRepositoryImpl` copies the video into
  **device-protected private storage** and saves a **poster JPEG of the first
  frame**; the selection switches to them and old files are deleted. The
  wallpaper recognises the same video (`sourceUri`) and keeps playing. The
  copy starts 4 s later on a single low-priority thread, so it doesn't compete
  with the new wallpaper starting up. The system screen is opened *for a
  result*: when the wallpaper was applied the app returns to the list without
  reloading the preview's video. The wallpaper survives reboots and the original being
  deleted; only uninstalling or "Clear storage" removes it.
- **VideoWallpaperService** (`directBootAware`): a single `WallpaperRenderer`
  (its own GL thread and EGL context) owns the wallpaper surface for its whole
  life. ExoPlayer decodes into the renderer's `SurfaceTexture`; video frames and
  the poster are drawn as textures with the same crop/stretch math, so the surface
  never changes producer (no black/white flashes) and framing doesn't depend on
  OEM MediaCodec scaling. Playback only pauses on the user's double tap.
  The decoder exists only while visible: hidden → pause, release after 10 s and
  remember the position; the last frame stays in the texture, and when visible
  again a new player continues from that position. The first-frame poster is
  shown only until the first video frame (boot, new video, errors). Audio track
  disabled when muted, small buffers, touch events only when double-tap is
  enabled. The renderer reuses one vertex buffer and cached GL locations, so
  drawing a frame allocates nothing (no GC pauses in the shared process).

## Privacy

- No `INTERNET` or `ACCESS_NETWORK_STATE` permission (the latter, merged in by
  Media3, is removed with `tools:node="remove"`). No analytics or crash
  reporting libraries.
- `allowBackup="false"` plus backup / data-extraction rules that exclude every
  domain: the private copy of the user's video is never sent to cloud backup or
  copied to a new device (on Android 12+ `allowBackup` alone doesn't stop
  device-to-device transfer).
- No disk caches: Coil's disk cache is off and ExoPlayer has none. The only
  files written are the wallpaper's video copy and poster, replaced when a new
  video is applied and removed on uninstall or "Clear storage".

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
