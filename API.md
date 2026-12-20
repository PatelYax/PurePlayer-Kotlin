# PurePlayer-Kotlin API Documentation

## Overview

PurePlayer-Kotlin is a feature-rich video player built on Jetpack Media3 and Jetpack Compose, designed to provide an optimal playback experience for both mobile and Android TV devices.

## Core Components

### PurePlayerController

The main controller class that provides all playback functionality.

```kotlin
class PurePlayerController(
    context: Context,
    isTvDevice: Boolean = false
) : PlayerControls
```

#### Constructor Parameters
- `context`: Android application context
- `isTvDevice`: Flag indicating if this is an Android TV device (enables different behavior)

#### Methods

##### Basic Playback Control
```kotlin
fun play()
fun pause()
fun replay()
fun seekTo(seconds: Number)
fun seekBy(seconds: Number)
```

##### Volume and Audio Control
```kotlin
fun setVolume(level: Number)
fun setMuted(value: Boolean)
fun setPlaybackRate(rate: Number)
```

##### Track Selection
```kotlin
fun selectAudio(track: AudioTrack?)
fun selectSubtitle(track: SubtitleTrack?)
fun selectVideoQuality(quality: Int): Boolean
```

##### Special Actions
```kotlin
fun skipIntro(positionMs: Long)
fun skipCredits()
fun nextEpisode()
fun previousEpisode()
fun onSaveProgress(reason: String?)
```

##### Gesture Handling
```kotlin
fun handleDoubleTap(position: String)
fun handleTimelineScrub(position: Float)
fun handleBrightnessAdjust(delta: Float)
fun handlePinch(scale: Float)
fun handleSingleTap()
```

##### Orientation Management
```kotlin
fun handleAutoRotate(width: Int, height: Int)
fun lockOrientation(orientation: String)
fun unlockOrientation()
```

#### Properties
- `position`: Current playback position in milliseconds
- `duration`: Total duration in milliseconds
- `isPlaying`: Playback state
- `ended`: Whether playback has ended
- `volume`: Current volume level (0.0-1.0)
- `muted`: Mute state
- `playbackRate`: Current playback rate

### PlayerControls Interface

```kotlin
interface PlayerControls {
    fun play()
    fun pause()
    fun replay()
    fun seekTo(seconds: Number)
    fun seekBy(seconds: Number)
    fun setVolume(level: Number)
    fun setMuted(value: Boolean)
    fun setPlaybackRate(rate: Number)
    fun selectAudio(track: AudioTrack?)
    fun selectSubtitle(track: SubtitleTrack?)
    fun selectVideoQuality(quality: Int): Boolean
    fun getPlaybackSnapshot(): PlaybackSnapshot?
    fun skipIntro(positionMs: Long)
    fun skipCredits()
    fun nextEpisode()
    fun previousEpisode()
    fun onSaveProgress(reason: String?)
}
```

### Data Classes

#### PlaybackSnapshot
```kotlin
data class PlaybackSnapshot(
    val position: Long,
    val duration: Long? = null,
    val ended: Boolean = false,
    val bufferedPosition: Long? = null
)
```

#### AudioTrack
```kotlin
data class AudioTrack(
    val id: Long,
    val language: String?,
    val label: String?,
    val name: String?,
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val channelCount: Int = 0
)
```

#### SubtitleTrack
```kotlin
data class SubtitleTrack(
    val id: Long,
    val language: String?,
    val label: String?,
    val name: String?,
    val isDefault: Boolean = false,
    val isForced: Boolean = false
)
```

## Buffer Management

PurePlayer implements custom buffer management to handle high-bitrate content:

- **TV Devices**: 96MB buffer cap
- **Mobile Devices**: 128MB buffer cap

## Gesture Handling

### Touch Seeking & Timeline Scrubbing
- Single Tap: Toggles playback controls visibility
- Double-Tap Left/Right: Seek ±10s with accumulation and preview
- Timeline Scrubber: Drag to preview and release to seek

### Brightness Control
- Left-edge swipe adjusts screen brightness between 5% and 100%
- Persistence via `pureplayer_brightness.txt` file
- System brightness restore on exit

### Pinch-to-Zoom
- Two-finger spread → 'cover' (Fill) mode
- Two-finger pinch → 'contain' (Fit) mode
- TV devices always use 'contain' mode

## Cast Integration

Full Google Cast support with:
- Track ID preservation during subtitle changes
- Session management
- Quality handling across casting sessions

## Usage Example

```kotlin
class MainActivity : ComponentActivity() {
    private lateinit var playerController: PurePlayerController
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize controller
        playerController = PurePlayerController(this, isTvDevice = false)
        
        // Basic playback
        playerController.play()
        playerController.seekTo(30.0)
        
        // Track selection
        val audioTrack = AudioTrack(1, "en", "English", "English")
        playerController.selectAudio(audioTrack)
        
        // Handle gestures
        playerController.handleDoubleTap("left")
    }
}
```

## Build Configuration

Add to your app's `build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":pureplayer"))
}
```

## License

MIT