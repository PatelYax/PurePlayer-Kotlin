# PurePlayer-Kotlin (`:pureplayer`)

Standalone **Kotlin Android Library (`com.pureplayer`)** built with **Jetpack Media3 (`ExoPlayer`)**, **Jetpack Compose**, and **Android TV (`androidx.tv:tv-material`)** — designed to be embedded as a Git submodule in OTT and media apps for Android Phone, Tablet, and Android TV / Google TV.

---

## Features

- **4K Remux & Dolby Vision Buffer Management:** Custom `DefaultLoadControl` (`96 MB` cap on TV, `128 MB` cap on Mobile, `15,000 ms` min / `50,000 ms` max buffer, `1,500 ms` playback start / `3,000 ms` rebuffer threshold, `10,000 ms` back-buffer) in `PurePlayerController`, plus automatic emulator `goldfish` decoder fallback.
- **Adaptive Mobile & TV UI (`PurePlayerView`):**
  - **Mobile:** Left/right vertical brightness & volume swipe gestures (with `48.dp` system-edge guard so edge swipes for nav/status bars don't alter brightness/volume), interactive brightness bar (defaults to system brightness + persisted preference), pinch-to-zoom, instant multi-tap `-10s` / `+10s` burst seek, horizontal scrub bar, lock controls, aspect ratio toggle (`Fit` / `Fill` / `Zoom`), and automatic landscape orientation.
  - **Android TV / Google TV:** D-pad short-press `-10s` / `+10s` burst seek and accelerating hold-seek (works even while overlay is visible, `16s/s` up to configurable `maxHoldSeekRatePerSec = 120f`), radial-gradient focus glow, `PosterLoadingOverlay`, `PauseDetailsOverlay`, and `Dialog`-isolated `TrackSettingsSheet`.
- **Material 3 Expressive Support (`useMaterial3`):** Defaults to `useMaterial3 = true` for the M3 shape-morphing `LoadingIndicator` on buffering/loading overlays, or pass `useMaterial3 = false` to use the classic `CircularProgressIndicator`. Supports Android 7.0+ (`minSdk = 24`).
- **Track Selection & Automatic Fallback:**
  - Inspects and selects **Audio**, **Subtitles**, **Video Quality**, and **Playback Speed** (`0.5x`–`2.0x`).
  - Supports `PreferredTracks` auto-selection on load (falling back to closest supported quality or first supported audio track) and a `4000 ms` error guard that automatically reverts unsupported audio/quality selections.
- **OTT Hooks:** `initialPositionMs` resume, `15 s` `onCheckpoint`, `onSaveProgress`, `onTracksChanged`, `introStartSec` / `introEndSec` / `creditsStartSec` timed `SkipTimedButton`, and `onNextEpisode` / `onPreviousEpisode`.
- **Google Cast & Local Proxy Server:**
  - `PurePlayerCastManager` uses direct `CastContext` + `SessionManagerListener<CastSession>` + `RemoteMediaClient` (avoiding Media3 `CastPlayer` timeline crashes), exposes `CastTrackInfo` for Cast Audio/Subtitle switching, syncs playback progress every `10s` even when locked, and emits `castEnded` on `IDLE_REASON_FINISHED`.
  - `PurePlayerLocalCastServer` prioritizes the phone's Wi-Fi LAN IP, handles CORS preflight & HTTP `Range` requests, rewrites HLS `.m3u8` playlists/segments (normalizing disguised fMP4 `.m4s`/`init.mp4` and TS segments and preserving `.vtt`/`.srt` MIME types), and supports an optional `CastTranscoder` hook for mobile FFmpeg remuxing.
  - `CastKeepAliveService` (`FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`) + `WakeLock`/`WifiLock` keep the proxy server unfrozen while the phone screen is locked during Cast, and `PurePlayerView` auto-pauses local `ExoPlayer` on `ON_STOP` when not casting.
- **Native Utilities:** `PurePlayerMkvFixer` (EBML MKV/WebM SeekHead repair + `MkvRepairModal`), `PurePlayerUnzipper`, and `VideoUrlParser`.

---

## Integrating via Git Submodule & Gradle Setup

Keeping submodules under `submodules/` keeps external libraries separate from your app's `app/` and `gradle/` directories.

1. **Add `PurePlayer-Kotlin` as a Git submodule:**
   ```powershell
   git submodule add https://github.com/PatelYax/PurePlayer-Kotlin.git submodules/PurePlayer-Kotlin
   ```
   *(When cloning a repo that already uses this submodule, run `git clone --recurse-submodules <repo-url>`.)*

2. **Configure `settings.gradle.kts` in your host app:**
   ```kotlin
   pluginManagement {
       repositories {
           google()
           mavenCentral()
           gradlePluginPortal()
       }
   }

   dependencyResolutionManagement {
       repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
       repositories {
           google()
           mavenCentral()
       }
   }

   rootProject.name = "YourApp"
   include(":app", ":pureplayer")
   project(":pureplayer").projectDir = file("submodules/PurePlayer-Kotlin/pureplayer")
   ```

3. **Align `gradle/libs.versions.toml` in your host app:**
   `:pureplayer` uses `libs.*` from the root version catalog (`compileSdk = 37`, `minSdk = 24`, `media3 = "1.5.1"`, `composeMaterial3 = "1.5.0"`, `tv-material = "1.0.1"`). Ensure your host `gradle/libs.versions.toml` defines:
   ```toml
   [versions]
   agp = "9.2.1"
   kotlin = "2.1.20"
   coreKtx = "1.16.0"
   media3 = "1.5.1"
   composeBom = "2025.05.00"
   lifecycleRuntimeKtx = "2.9.0"
   material3 = "1.5.0"
   tv-material = "1.0.1"

   [libraries]
   androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }
   androidx-lifecycle-runtime-ktx = { group = "androidx.lifecycle", name = "lifecycle-runtime-ktx", version.ref = "lifecycleRuntimeKtx" }
   media3-exoplayer = { group = "androidx.media3", name = "media3-exoplayer", version.ref = "media3" }
   media3-exoplayer-hls = { group = "androidx.media3", name = "media3-exoplayer-hls", version.ref = "media3" }
   media3-exoplayer-dash = { group = "androidx.media3", name = "media3-exoplayer-dash", version.ref = "media3" }
   media3-ui = { group = "androidx.media3", name = "media3-ui", version.ref = "media3" }
   media3-session = { group = "androidx.media3", name = "media3-session", version.ref = "media3" }
   media3-cast = { group = "androidx.media3", name = "media3-cast", version.ref = "media3" }
   androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
   androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3", version.ref = "material3" }
   tv-material = { group = "androidx.tv", name = "tv-material", version.ref = "tv-material" }
   ```

4. **Add the dependency in `app/build.gradle.kts`:**
   ```kotlin
   plugins {
       id("com.android.application")
       id("org.jetbrains.kotlin.android")
       id("org.jetbrains.kotlin.plugin.compose")
   }

   dependencies {
       implementation(project(":pureplayer"))
   }
   ```

5. **Configure `AndroidManifest.xml` (HTTP playback & TV support):**
   ```xml
   <uses-permission android:name="android.permission.INTERNET" />
   <uses-feature android:name="android.software.leanback" android:required="false" />

   <application android:usesCleartextTraffic="true" ...>
       <activity
           android:name=".MainActivity"
           android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize" ... />
   </application>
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
    useMaterial3 = true, // true: M3 morphing LoadingIndicator; false: classic CircularProgressIndicator
    maxHoldSeekRatePerSec = 120f,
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
