# PurePlayer Library

A standalone Kotlin Android video player built on Jetpack Media3 and Jetpack Compose.

## Features

- ✅ 4K Remux & Dolby Vision support with optimized buffer management (96MB/128MB caps)
- ✅ HLS, DASH, MP4 playback via ExoPlayer
- ✅ Audio/Subtitle track switching
- ✅ Google Cast integration
- ✅ Android TV D-pad navigation support
- ✅ Dark theme UI

## Usage

Add to your app's `build.gradle.kts`:

```kotlin
implementation(project(":pureplayer"))
```

Then use:

```kotlin
val player = PurePlayerController(context)
val view = PurePlayerView(this).apply { attachPlayer(player) }
```

## API Reference

### Main Components

- `PurePlayerController` - ExoPlayer wrapper with load control
- `PurePlayerView` - Player surface view (SurfaceView)
- `MobilePlayerOverlay` - Touch gestures for mobile
- `TvPlayerOverlay` - D-pad controls for TV
- `TrackSettingsSheet` - Audio/Subtitle/Quality selection
- `PauseDetailsOverlay` - Show episode details on pause

### Cast Integration

- `PurePlayerCastManager` - Google Cast sync with track preservation
- `PurePlayerLocalCastServer` - Serve local files to Cast devices
