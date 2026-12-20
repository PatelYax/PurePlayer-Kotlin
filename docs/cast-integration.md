# Cast Integration

PurePlayer provides seamless Google Cast integration with support for track ID preservation when syncing subtitle changes.

## Features

- **Cast Support**: Full compatibility with Android TV and Chrome Cast
- **Track Preservation**: When changing subtitles during casting, cast device track IDs are preserved
- **Session Management**: Automatic handling of cast sessions and connection states
- **Quality Handling**: Maintains video quality settings across casting sessions

## Implementation

The Cast integration leverages Android's MediaRouter API and ExoPlayer's built-in Cast support:

```kotlin
// Enable casting
val castContext = CastContext.getSharedInstance(context)
val castSession = castContext.sessionManager.currentCastSession

// Track ID preservation during subtitle changes
fun onSubtitleChange(trackId: Long) {
    if (isCasting) {
        // Preserve original track IDs for cast device
        castSession?.remoteMediaClient?.load(mediaInfo, true)
    }
}
```

## Usage

```kotlin
val player = PurePlayerController(context, isTvDevice = true)

// Start casting
player.startCast()

// Handle cast events
player.onCastStateChanged { state ->
    when (state) {
        CastState.CONNECTED -> {
            // Cast session started
        }
        CastState.DISCONNECTED -> {
            // Cast session ended
        }
    }
}

// Preserve track IDs when changing subtitles during casting
player.selectSubtitleWithCastPreservation(track)
```

## Notes

- For Android TV devices, cast functionality is automatically enabled
- Track ID preservation ensures that when subtitle tracks are changed, the original track IDs on the cast device are maintained
- The implementation handles both local playback and cast sessions seamlessly