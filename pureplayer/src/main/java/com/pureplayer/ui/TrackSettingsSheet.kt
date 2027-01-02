package com.pureplayer.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pureplayer.PurePlayerState
import com.pureplayer.cast.CastTrackInfo
import com.pureplayer.theme.PurePlayerColors
import com.pureplayer.tracks.PureTrackInfo
import com.pureplayer.tracks.VideoQualityOption

enum class TrackSettingsMode {
    AUDIO,
    SUBTITLES,
    QUALITY,
    SPEED,
}

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private data class SheetItem(
    val key: String,
    val label: String,
    val selected: Boolean?,
    val isPreferred: Boolean,
    val onClick: () -> Unit,
)

/**
 * Shared modal popup for Audio, Subtitles, Video Quality, and Playback Speed.
 */
@Composable
fun TrackSettingsSheet(
    mode: TrackSettingsMode,
    state: PurePlayerState,
    isTv: Boolean,
    castMode: Boolean = false,
    castAudioTracks: List<CastTrackInfo> = emptyList(),
    castSubtitleTracks: List<CastTrackInfo> = emptyList(),
    onSelectCastAudio: (Long) -> Unit = {},
    onSelectCastSubtitle: (Long?) -> Unit = {},
    onSelectAudio: (PureTrackInfo) -> Unit,
    onSelectSubtitle: (PureTrackInfo?) -> Unit,
    onSelectQuality: (VideoQualityOption) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = PurePlayerColors.current
    val context = LocalContext.current
    var captionError by remember { mutableStateOf<String?>(null) }

    val heading = when (mode) {
        TrackSettingsMode.AUDIO -> "Audio tracks"
        TrackSettingsMode.SUBTITLES -> "Subtitles"
        TrackSettingsMode.QUALITY -> "Video quality"
        TrackSettingsMode.SPEED -> "Playback speed"
    }

    val items: List<SheetItem> = when (mode) {
        TrackSettingsMode.AUDIO -> if (castMode) {
            castAudioTracks.mapIndexed { idx, track ->
                SheetItem(
                    key = "ca_${track.id}_$idx",
                    label = track.label,
                    selected = track.isSelected,
                    isPreferred = track.isSelected,
                    onClick = {
                        onSelectCastAudio(track.id)
                        onDismiss()
                    },
                )
            }
        } else {
            state.audioTracks.mapIndexed { idx, track ->
                val isSel = track.isSelected ||
                    (state.selectedAudioTrack == null && idx == 0)
                SheetItem(
                    key = "a_${track.id}_$idx",
                    label = track.label,
                    selected = isSel,
                    isPreferred = isSel,
                    onClick = {
                        onSelectAudio(track)
                        onDismiss()
                    },
                )
            }
        }

        TrackSettingsMode.SUBTITLES -> if (castMode) {
            val offSelected = castSubtitleTracks.none { it.isSelected }
            buildList {
                add(
                    SheetItem(
                        key = "csub_off",
                        label = "Off",
                        selected = offSelected,
                        isPreferred = offSelected,
                        onClick = {
                            onSelectCastSubtitle(null)
                            onDismiss()
                        },
                    )
                )
                castSubtitleTracks.forEachIndexed { idx, track ->
                    add(
                        SheetItem(
                            key = "cs_${track.id}_$idx",
                            label = track.label,
                            selected = track.isSelected,
                            isPreferred = track.isSelected,
                            onClick = {
                                onSelectCastSubtitle(track.id)
                                onDismiss()
                            },
                        )
                    )
                }
            }
        } else {
            val offSelected = state.selectedSubtitleTrack == null
            buildList {
                add(
                    SheetItem(
                        key = "sub_off",
                        label = "Off",
                        selected = offSelected,
                        isPreferred = offSelected,
                        onClick = {
                            onSelectSubtitle(null)
                            onDismiss()
                        },
                    )
                )
                state.subtitleTracks.forEachIndexed { idx, track ->
                    add(
                        SheetItem(
                            key = "s_${track.id}_$idx",
                            label = track.label,
                            selected = track.isSelected,
                            isPreferred = track.isSelected,
                            onClick = {
                                onSelectSubtitle(track)
                                onDismiss()
                            },
                        )
                    )
                }
                add(
                    SheetItem(
                        key = "sub_style",
                        label = "Subtitle style: text and background colors",
                        selected = null,
                        isPreferred = false,
                        onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_CAPTIONING_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                captionError = "Open Settings > Accessibility > Captions to change subtitle style on this device."
                            }
                        },
                    )
                )
            }
        }

        TrackSettingsMode.QUALITY -> {
            val autoSelected = state.selectedQuality is VideoQualityOption.Auto
            val autoLabel = if (autoSelected && state.videoHeight > 0) {
                "Auto (${state.videoHeight}p)"
            } else {
                "Auto"
            }
            buildList {
                add(
                    SheetItem(
                        key = "q_auto",
                        label = autoLabel,
                        selected = autoSelected,
                        isPreferred = autoSelected || !state.videoQualities.contains((state.selectedQuality as? VideoQualityOption.Height)?.height),
                        onClick = {
                            onSelectQuality(VideoQualityOption.Auto)
                            onDismiss()
                        },
                    )
                )
                state.videoQualities.forEach { height ->
                    val isSel = (state.selectedQuality as? VideoQualityOption.Height)?.height == height
                    add(
                        SheetItem(
                            key = "q_$height",
                            label = "${height}p",
                            selected = isSel,
                            isPreferred = isSel,
                            onClick = {
                                onSelectQuality(VideoQualityOption.Height(height))
                                onDismiss()
                            },
                        )
                    )
                }
            }
        }

        TrackSettingsMode.SPEED -> {
            SPEED_OPTIONS.map { rate ->
                val isSel = kotlin.math.abs(state.playbackRate - rate) < 0.01f
                SheetItem(
                    key = "spd_$rate",
                    label = if (rate == 1.0f) "1.0x (Normal)" else "${rate}x",
                    selected = isSel,
                    isPreferred = isSel,
                    onClick = {
                        onSelectSpeed(rate)
                        onDismiss()
                    },
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        // Use pointerInput (NOT clickable) on backdrop so backdrop is never a D-pad focus target
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xBF000000))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
                .padding(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xF80A0A0A))
                    .border(1.dp, Color(0xFF1F1F1F), RoundedCornerShape(16.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = heading,
                    color = colors.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (items.isEmpty()) {
                        item {
                            Text(
                                text = "No alternate tracks available.",
                                color = colors.muted,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    } else {
                        items(items, key = { it.key }) { entry ->
                            TrackOptionRow(
                                label = entry.label,
                                selected = entry.selected,
                                autoFocus = isTv && entry.isPreferred,
                                onClick = entry.onClick,
                            )
                        }
                    }

                    if (!captionError.isNullOrBlank()) {
                        item {
                            Text(
                                text = captionError.orEmpty(),
                                color = colors.error,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionRow(
    label: String,
    selected: Boolean?,
    autoFocus: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = PurePlayerColors.current
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(autoFocus, windowInfo.isWindowFocused) {
        if (autoFocus && windowInfo.isWindowFocused) {
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    val bg = when {
        focused -> colors.selected
        selected == true -> colors.accent.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val border = if (focused) colors.focus else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.5.dp, border, RoundedCornerShape(10.dp))
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = colors.text,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f),
        )
        if (selected == true) {
            Text(
                text = "✓",
                color = colors.accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
