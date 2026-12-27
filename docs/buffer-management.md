# Buffer Management

PurePlayer implements custom buffer management to optimize playback of high-bitrate content on both mobile and TV devices.

## Buffer Configuration

- **TV Devices**: 96MB buffer cap (optimized for 4K/Dolby Vision streams)
- **Mobile Devices**: 128MB buffer cap (for high-bitrate content)

## Implementation Details

The buffer configuration uses ExoPlayer's `DefaultLoadControl` with custom parameters in `PurePlayerController`:

```kotlin
const val TV_BUFFER_BYTES = 96 * 1024 * 1024      // 96 MB
const val MOBILE_BUFFER_BYTES = 128 * 1024 * 1024 // 128 MB
const val MIN_BUFFER_DURATION_MS = 15_000
const val MAX_BUFFER_DURATION_MS = 50_000
const val PLAYBACK_BUFFER_MS = 1_500
const val REBUFFER_MS = 3_000
// Plus .setBackBuffer(10_000, true) and .setPrioritizeTimeOverSizeThresholds(true)
```

## Rationale

ExoPlayer's default buffer behavior (around 12.5 MB) is insufficient for high-bitrate 4K Remux/DV streams (~10-16 MB/s), causing frequent rebuffering on slower connections. The custom buffer sizes ensure:

- Smooth playback on 200 Mbps connections
- ~8-12 seconds ahead buffering without exhausting device RAM
- Optimized performance across different device types

## Usage

Buffer management is automatically applied based on the `isTvDevice` parameter in `PurePlayerController`.