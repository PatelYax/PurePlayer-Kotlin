# PurePlayer-Kotlin (`:pureplayer`)

Standalone **Kotlin Android Library (`com.pureplayer`)** built with **Jetpack Media3 (`ExoPlayer`)**, **Jetpack Compose**, and **Android TV (`androidx.tv:tv-material`)** — designed to be embedded as a Git submodule in OTT and media apps for Android Phone, Tablet, and Android TV / Google TV.

---

## Features

- **4K Remux & Dolby Vision Buffer Management:** Custom `DefaultLoadControl` (`96 MB` cap on TV, `128 MB` cap on Mobile, `30,000 ms` min/max buffer, `2,000 ms` playback/rebuffer threshold) in `PurePlayerController`.
- **Adaptive Mobile & TV UI (`PurePlayerView`):**
  - **Mobile:** Left/right vertical brightness & volume swipe gestures, interactive brightness bar (defaults to system brightness + persisted preference), instant multi-tap `-10s` / `+10s` burst seek, horizontal scrub bar, lock controls, aspect ratio toggle (`Fit` / `Fill` / `Zoom`), and automatic landscape orientation.
  - **Android TV / Google TV:** D-pad short-press `-10s` / `+10s` burst seek and accelerating hold-seek (`16s/s` up to configurable `maxHoldSeekRatePerSec`), radial-gradient focus glow, `PosterLoadingOverlay`, `PauseDetailsOverlay`, and `Dialog`-isolated `TrackSettingsSheet`.
- **Track Selection & Automatic Fallback:**
  - Inspects and selects **Audio**, **Subtitles**, **Video Quality**, and **Playback Speed** (`0.5x`–`2.0x`).
  - Supports `PreferredTracks` auto-selection on load (falling back to closest supported quality or first supported audio track) and a `4000 ms` error guard that automatically reverts unsupported audio/quality selections.
- **OTT Hooks:** `initialPositionMs` resume, `15 s` `onCheckpoint`, `onSaveProgress`, `onTracksChanged`, `introStartSec` / `introEndSec` / `creditsStartSec` timed `SkipTimedButton`, and `onNextEpisode` / `onPreviousEpisode`.
- **Google Cast & Local Server:** `PurePlayerCastManager` + `PurePlayerLocalCastServer` (HTTP Range server for `file://` and `content://` media).
- **Native Utilities:** `PurePlayerMkvFixer` (EBML MKV/WebM SeekHead repair + `MkvRepairModal`), `PurePlayerUnzipper`, and `VideoUrlParser`.

---

## Integrating via Git Submodule

1. Add `PurePlayer-Kotlin` as a submodule in your host app repository:
   ```powershell
   git submodule add https://github.com/PatelYax/PurePlayer-Kotlin.git submodules/PurePlayer-Kotlin
   ```

2. Include `:pureplayer` in your host app's `settings.gradle.kts`:
   ```kotlin
   include(":app", ":pureplayer")
   project(":pureplayer").projectDir = file("submodules/PurePlayer-Kotlin/pureplayer")
   ```

3. Add the module dependency in `app/build.gradle.kts`:
   ```kotlin
   dependencies {
       implementation(project(":pureplayer"))
   }
   ```

---

## Usage Example

```kotlin
val controller = PurePlayerController(
    context = context,
    onCheckpoint = { snapshot -> /* save periodic progress */ },
    onSaveProgress = { reason, snapshot -> /* save on pause/exit/ended */ },
    onTracksChanged = { audio, subtitle, quality -> /* persist user preferences */ },
    // Receives current PurePlayerController (currentUri, state.value, getSnapshot(), currentHeaders)
    onNextEpisode = { ctrl ->
        val nextUrl = computeNextUrl(ctrl.currentUri, ctrl.getSnapshot())
        if (nextUrl != null) ctrl.load(nextUrl, headers = ctrl.currentHeaders)
    },
    onPreviousEpisode = { ctrl ->
        val prevUrl = computePrevUrl(ctrl.currentUri)
        if (prevUrl != null) ctrl.load(prevUrl, headers = ctrl.currentHeaders)
    },
    // Or pass static URLs directly:
    // nextEpisodeUrl = "https://example.com/ep2.m3u8",
    // previousEpisodeUrl = "https://example.com/ep0.m3u8",
)

controller.load(
    uri = "https://example.com/stream.m3u8",
    headers = mapOf("Referer" to "https://example.com"),
    initialPositionMs = 45_000L,
    preferredTracks = PreferredTracks(
        audioLanguage = "English",
        quality = "1080p",
    ),
    autoFixSeekIndex = true,
)

PurePlayerView(
    controller = controller,
    title = "Beyond the Blue",
    subtitle = "Season 1, Episode 1",
    posterUrl = "https://example.com/poster.jpg",
    pauseMetadata = PauseMetadata(
        name = "Beyond the Blue",
        imageUrl = "https://example.com/poster.jpg",
        detailLine = "2026 • ★ 8.4 • Sci-Fi",
        description = "A deep-space survey crew follows a forgotten signal...",
    ),
    // Dynamic timedActions (startSec/endSec OR secondsBeforeEnd), matching TimedPlayerAction in PurePlayer.tsx
    timedActions = listOf(
        PureTimedAction(
            id = "recap",
            label = "Skip Recap",
            startSec = 0.0,
            endSec = 15.0,
            onPress = { ctrl -> ctrl.seekToMs(15_000L) },
        ),
        PureTimedAction(
            id = "intro",
            label = "Skip Intro",
            startSec = 15.0,
            endSec = 45.0,
            onPress = { ctrl -> ctrl.seekToMs(45_000L) },
        ),
        PureTimedAction(
            id = "next",
            label = "Next Episode",
            secondsBeforeEnd = 20.0,
            onPress = { ctrl -> ctrl.nextEpisode() },
        ),
    ),
    hasPreviousEpisode = false,
    hasNextEpisode = true,
    onExit = { /* navigate back */ },
)
```

---

## Customizing Colors (`PurePlayerTheme`)

Wrap your UI in `PurePlayerTheme` (or pass `colors = PurePlayerPalette(...)` to `PurePlayerView`) to propagate your app's palette across all player overlays, seekbars, popups, loading screens, and modals:

```kotlin
PurePlayerTheme(
    colors = PurePlayerPalette(
        background = Color(0xFF070B13),
        surface = Color(0xFF101A2B),
        accent = Color(0xFF84BCFF),
        primary = Color(0xFF1758D4),
        focus = Color(0xFFB9DCFF),
    )
) {
    PurePlayerView(controller = controller, onExit = { ... })
}
```

---

## Build Library

```powershell
.\gradlew.bat :pureplayer:assembleDebug
```

## Demo App

The standalone demo app (`com.pureplayer.app`) lives in `PurePlayer-App-Kotlin`.
