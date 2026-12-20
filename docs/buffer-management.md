# Buffer Management

PurePlayer implements custom buffer management to optimize playback of high-bitrate content on both mobile and TV devices.

## Buffer Configuration

- **TV Devices**: 96MB buffer cap (optimized for 4K/Dolby Vision streams)
- **Mobile Devices**: 128MB buffer cap (for high-bitrate content)

## Implementation Details

The buffer configuration uses ExoPlayer's `LoadControl` with custom parameters:

```kotlin
val TV_BUFFER_OPTIONS = LoadControl(
    minBufferMs = 2000,
    maxBufferMs = 30000,
    bufferForPlaybackMs = 2000,
    bufferForPlaybackAfterRebufferMs = 5000,
    targetBufferBytes = 96 * 1024 * 1024, // 96 MB
    prioritizeTimeOverSizeThreshold = false
)

val MOBILE_BUFFER_OPTIONS = LoadControl(
    minBufferMs = 2000,
    maxBufferMs = 30000,
    bufferForPlaybackMs = 2000,
    bufferForPlaybackAfterRebufferMs = 5000,
    targetBufferBytes = 128 * 1024 * 1024, // 128 MB
    prioritizeTimeOverSizeThreshold = false
)
```

## Rationale

ExoPlayer's default buffer behavior (around 12.5 MB) is insufficient for high-bitrate 4K Remux/DV streams (~10-16 MB/s), causing frequent rebuffering on slower connections. The custom buffer sizes ensure:

- Smooth playback on 200 Mbps connections
- ~8-12 seconds ahead buffering without exhausting device RAM
- Optimized performance across different device types

## Usage

Buffer management is automatically applied based on the `isTvDevice` parameter in `PurePlayerController`.