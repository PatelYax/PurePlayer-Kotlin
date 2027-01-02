package com.pureplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pureplayer.PurePlaybackState
import com.pureplayer.PurePlayerController
import com.pureplayer.PurePlayerState
import com.pureplayer.theme.PurePlayerColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ResizeModeLabel(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom"),
}

@Composable
fun MobilePlayerOverlay(
    controller: PurePlayerController,
    state: PurePlayerState,
    title: String,
    subtitle: String,
    pauseMetadata: PauseMetadata?,
    brightness: Float,
    onBrightnessChange: (Float) -> Unit,
    resizeMode: ResizeModeLabel,
    onCycleResizeMode: () -> Unit,
    onSetResizeMode: (ResizeModeLabel) -> Unit = {},
    castAvailable: Boolean,
    isCasting: Boolean,
    castDeviceName: String? = null,
    castIsPlaying: Boolean = true,
    castAudioCount: Int = 0,
    castSubtitleCount: Int = 0,
    onCastPlayPause: () -> Unit = {},
    onCastSeekBy: (Long) -> Unit = {},
    onStopCasting: () -> Unit = {},
    onCastClick: () -> Unit,
    skipIntro: PureSkipIntro? = null,
    timedActions: List<PureTimedAction> = emptyList(),
    introStartSec: Double?,
    introEndSec: Double?,
    creditsStartSec: Double?,
    hasPreviousEpisode: Boolean,
    hasNextEpisode: Boolean,
    useMaterial3: Boolean = true,
    onOpenSettings: (TrackSettingsMode) -> Unit,
    onExit: () -> Unit,
) {
    val colors = PurePlayerColors.current
    val scope = rememberCoroutineScope()
    val viewConfig = LocalViewConfiguration.current

    var controlsVisible by remember { mutableStateOf(true) }
    var showPauseDetails by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var containerWidth by remember { mutableFloatStateOf(1080f) }
    var containerHeight by remember { mutableFloatStateOf(720f) }

    // Instant multi-tap seek state matching useSeekGestures.ts
    var pendingTargetMs by remember { mutableStateOf<Long?>(null) }
    var seekBaseMs by remember { mutableLongStateOf(0L) }
    var seekFeedback by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (direction -1/+1, seconds)
    var lastTapDir by remember { mutableStateOf<Int?>(null) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var tapWaitJob by remember { mutableStateOf<Job?>(null) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }

    var hudLabel by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var zoomBadge by remember { mutableStateOf<String?>(null) }
    val latestResizeMode by rememberUpdatedState(resizeMode)
    val latestOnSetResizeMode by rememberUpdatedState(onSetResizeMode)
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }

    var dismissedActionId by remember { mutableStateOf<String?>(null) }
    val activeTimedAction = if (!isLocked && !showPauseDetails) {
        resolveActiveTimedAction(
            timedActions = timedActions,
            skipIntro = skipIntro,
            introStartSec = introStartSec,
            introEndSec = introEndSec,
            creditsStartSec = creditsStartSec,
            hasNextEpisode = hasNextEpisode,
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            dismissedId = dismissedActionId,
        )
    } else null

    val latestState by rememberUpdatedState(state)
    val latestBrightness by rememberUpdatedState(brightness)

    fun cancelSeekBurst() {
        tapWaitJob?.cancel()
        tapWaitJob = null
        seekCommitJob?.cancel()
        seekCommitJob = null
        pendingTargetMs = null
        lastTapDir = null
        seekFeedback = null
    }

    fun queueSeekStep(direction: Int) {
        tapWaitJob?.cancel()
        tapWaitJob = null
        val curPos = latestState.positionMs
        val dur = latestState.durationMs
        if (pendingTargetMs == null) {
            seekBaseMs = curPos
        }
        val rawNext = (pendingTargetMs ?: curPos) + direction * 10_000L
        val next = if (dur != null && dur > 0L) rawNext.coerceIn(0L, dur) else rawNext.coerceAtLeast(0L)
        pendingTargetMs = next

        val deltaMs = next - seekBaseMs
        val feedbackDir = if (deltaMs == 0L) direction else if (deltaMs < 0L) -1 else 1
        val secs = (abs(deltaMs) / 1000.0).roundToInt()
        seekFeedback = feedbackDir to secs

        seekCommitJob?.cancel()
        seekCommitJob = scope.launch {
            delay(360L)
            pendingTargetMs?.let { controller.seekToMs(it) }
            pendingTargetMs = null
            lastTapDir = null
            seekFeedback = null
        }
    }

    fun handleSurfaceTap(tapX: Float) {
        val frac = if (containerWidth > 0f) tapX / containerWidth else 0.5f
        val dir = when {
            frac < 0.4f -> -1
            frac > 0.6f -> 1
            else -> null
        }

        if (pendingTargetMs != null && dir != null && !isLocked) {
            queueSeekStep(dir)
            return
        }

        val now = System.currentTimeMillis()
        if (dir != null && !isLocked && lastTapDir == dir && (now - lastTapTime) <= 300L) {
            lastTapDir = null
            queueSeekStep(dir)
            return
        }

        tapWaitJob?.cancel()
        if (dir == null || isLocked) {
            cancelSeekBurst()
            controlsVisible = !controlsVisible
            return
        }

        lastTapDir = dir
        lastTapTime = now
        tapWaitJob = scope.launch {
            delay(300L)
            lastTapDir = null
            controlsVisible = !controlsVisible
        }
    }

        // Timed action evaluation handled by resolveActiveTimedAction above

    LaunchedEffect(controlsVisible, state.isPlaying, isScrubbing, isCasting) {
        if (isCasting) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (controlsVisible && state.isPlaying && !isScrubbing) {
            delay(3500)
            controlsVisible = false
        }
    }

    LaunchedEffect(state.isPlaying, state.isBuffering, state.playbackState, isLocked, isScrubbing, pauseMetadata, isCasting) {
        if (!isCasting && !state.isPlaying && !state.isBuffering && state.playbackState != PurePlaybackState.LOADING &&
            !isLocked && !isScrubbing && pauseMetadata != null
        ) {
            delay(2500)
            if (!state.isPlaying && !isScrubbing) {
                controlsVisible = false
                showPauseDetails = true
            }
        } else {
            showPauseDetails = false
        }
    }

    LaunchedEffect(hudLabel) {
        if (hudLabel != null) {
            delay(1100)
            hudLabel = null
        }
    }

    LaunchedEffect(zoomBadge) {
        if (zoomBadge != null) {
            delay(1100)
            zoomBadge = null
        }
    }

    val isLoading = state.isBuffering || state.playbackState == PurePlaybackState.LOADING

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isCasting) Modifier.background(Color.Black) else Modifier)
            .onSizeChanged {
                containerWidth = it.width.toFloat().coerceAtLeast(1f)
                containerHeight = it.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(isLocked) {
                val touchSlop = viewConfig.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val startX = down.position.x
                    val startY = down.position.y
                    val edgeGuardPx = 48.dp.toPx()
                    val isSystemEdge = startY < edgeGuardPx ||
                        startY > containerHeight - edgeGuardPx ||
                        startX < edgeGuardPx ||
                        startX > containerWidth - edgeGuardPx
                    var draggingVertical = false
                    var isPinching = false
                    var zoomAccum = 1f
                    var dragStartVal = if (startX < containerWidth / 2f) latestBrightness else latestState.volume
                    var totalDy = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }

                        if (!isLocked && pressedCount >= 2) {
                            if (!isPinching) {
                                isPinching = true
                                draggingVertical = false
                                zoomAccum = 1f
                                cancelSeekBurst()
                            }
                            zoomAccum *= event.calculateZoom()
                            event.changes.forEach { it.consume() }
                            if (zoomAccum > 1.12f) {
                                if (latestResizeMode != ResizeModeLabel.ZOOM) {
                                    latestOnSetResizeMode(ResizeModeLabel.ZOOM)
                                    zoomBadge = "Zoomed to Fill"
                                }
                                zoomAccum = 1f
                            } else if (zoomAccum < 0.88f) {
                                if (latestResizeMode != ResizeModeLabel.FIT) {
                                    latestOnSetResizeMode(ResizeModeLabel.FIT)
                                    zoomBadge = "Original Fit"
                                }
                                zoomAccum = 1f
                            }
                            continue
                        }

                        if (isPinching) {
                            if (pressedCount == 0) break
                            continue
                        }

                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!draggingVertical) {
                                handleSurfaceTap(startX)
                            }
                            break
                        }

                        val delta = change.positionChange()
                        totalDy += delta.y
                        if (!isLocked && !isSystemEdge && !draggingVertical && abs(totalDy) > touchSlop) {
                            draggingVertical = true
                            cancelSeekBurst()
                            dragStartVal = if (startX < containerWidth / 2f) latestBrightness else latestState.volume
                        }
                        if (draggingVertical && !isLocked) {
                            change.consume()
                            val step = -delta.y / (containerHeight * 0.7f)
                            dragStartVal = (dragStartVal + step).coerceIn(0f, 1f)
                            if (startX < containerWidth / 2f) {
                                val clamped = dragStartVal.coerceAtLeast(0.01f)
                                onBrightnessChange(clamped)
                                hudLabel = "Brightness" to clamped
                            } else {
                                controller.setVolume(dragStartVal)
                                hudLabel = "Volume" to dragStartVal
                            }
                        }
                    }
                }
            }
    ) {
        if (isLoading && (!controlsVisible || isLocked || showPauseDetails)) {
            if (useMaterial3) {
                @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                LoadingIndicator(
                    color = colors.accent,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                CircularProgressIndicator(
                    color = colors.accent,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        } else if (state.error != null && (!controlsVisible || isLocked) && !showPauseDetails) {
            Text(
                text = state.error,
                color = colors.error,
                fontSize = 15.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
            )
        }

        // Instant multi-tap seek feedback matching PurePlayer.tsx `styles.seekFeedback`
        seekFeedback?.let { (dir, secs) ->
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.5f)
                    .align(if (dir < 0) Alignment.CenterStart else Alignment.CenterEnd),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (dir < 0) PurePlayerIcons.BackwardChevrons else PurePlayerIcons.ForwardChevrons,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "${if (dir < 0) "-" else "+"}${secs}s",
                        color = colors.text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Swipe HUD pill
        hudLabel?.let { (label, level) ->
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surface.copy(alpha = 0.9f))
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (label == "Brightness") PurePlayerIcons.Brightness else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = label,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(
                        text = "$label: ${(level * 100).toInt()}%",
                        color = colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (label == "Brightness" && state.isHdr) {
                        Text(
                            text = "HDR • Limited by system tone-mapping",
                            color = colors.text.copy(alpha = 0.65f),
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }

        zoomBadge?.let { label ->
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surface.copy(alpha = 0.9f))
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AspectRatio,
                    contentDescription = label,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label,
                    color = colors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (isLocked && controlsVisible) {
            IconButton(
                onClick = { isLocked = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(colors.surface.copy(alpha = 0.85f)),
            ) {
                Icon(
                    imageVector = PurePlayerIcons.LockOpen,
                    contentDescription = "Unlock controls",
                    tint = colors.accent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        // Main unlocked controls matching PurePlayer.tsx layout
        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !showPauseDetails,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.75f),
                            0.28f to Color.Transparent,
                            0.68f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.9f),
                        )
                    )
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                            )
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onExit) {
                        Icon(
                            imageVector = PurePlayerIcons.BackArrow,
                            contentDescription = "Back",
                            tint = colors.text.copy(alpha = 0.85f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                    ) {
                        Text(
                            text = title,
                            color = colors.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                color = colors.muted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasPreviousEpisode) {
                            IconButton(onClick = { controller.previousEpisode() }) {
                                Icon(PurePlayerIcons.Previous, "Previous", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                        }
                        if (hasNextEpisode) {
                            IconButton(onClick = { controller.nextEpisode() }) {
                                Icon(PurePlayerIcons.Next, "Next", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                        }
                        if (isCasting) {
                            if (castSubtitleCount > 0) {
                                IconButton(onClick = { onOpenSettings(TrackSettingsMode.SUBTITLES) }) {
                                    Icon(PurePlayerIcons.Subtitles, "Subtitles", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                }
                            }
                            if (castAudioCount > 1) {
                                IconButton(onClick = { onOpenSettings(TrackSettingsMode.AUDIO) }) {
                                    Icon(PurePlayerIcons.Audio, "Audio", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                }
                            }
                        } else {
                            IconButton(onClick = { onOpenSettings(TrackSettingsMode.SUBTITLES) }) {
                                Icon(PurePlayerIcons.Subtitles, "Subtitles", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                            if (state.audioTracks.size > 1) {
                                IconButton(onClick = { onOpenSettings(TrackSettingsMode.AUDIO) }) {
                                    Icon(PurePlayerIcons.Audio, "Audio", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                }
                            }
                            if (state.videoQualities.size > 1) {
                                IconButton(onClick = { onOpenSettings(TrackSettingsMode.QUALITY) }) {
                                    Icon(PurePlayerIcons.Quality, "Quality", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                }
                            }
                            IconButton(onClick = { onOpenSettings(TrackSettingsMode.SPEED) }) {
                                Icon(PurePlayerIcons.Speed, "Playback Speed", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                        }
                        if (castAvailable) {
                            IconButton(onClick = onCastClick) {
                                Icon(
                                    imageVector = Icons.Default.Cast,
                                    contentDescription = "Cast",
                                    tint = if (isCasting) colors.accent else colors.text.copy(alpha = 0.85f),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        if (!isCasting) {
                            IconButton(onClick = onCycleResizeMode) {
                                Icon(Icons.Default.AspectRatio, resizeMode.label, tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                            IconButton(onClick = { isLocked = true }) {
                                Icon(PurePlayerIcons.Lock, "Lock", tint = colors.text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }

                // Left-side Brightness Bar (hidden while casting)
                if (!isCasting && !isLoading && state.error == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Left))
                            .padding(start = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        var barHeightPx by remember { mutableFloatStateOf(106f) }
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(106.dp)
                                .onSizeChanged { barHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        onBrightnessChange((1f - offset.y / barHeightPx).coerceIn(0.01f, 1f))
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures { change, _ ->
                                        change.consume()
                                        onBrightnessChange((1f - change.position.y / barHeightPx).coerceIn(0.01f, 1f))
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(7.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xC952627B)),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(brightness.coerceIn(0.01f, 1f))
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.accent)
                                )
                            }
                        }
                        Icon(
                            imageVector = PurePlayerIcons.Brightness,
                            contentDescription = "Brightness",
                            tint = colors.text.copy(alpha = 0.85f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                // Center: loading spinner OR error OR perfectly aligned transport buttons
                Box(
                    modifier = Modifier.align(Alignment.Center),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading && !isCasting -> {
                            if (useMaterial3) {
                                @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                                LoadingIndicator(color = colors.accent)
                            } else {
                                CircularProgressIndicator(color = colors.accent)
                            }
                        }
                        state.error != null -> {
                            Text(
                                text = state.error,
                                color = colors.error,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                        }
                        seekFeedback == null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (isCasting) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .border(1.dp, colors.accent.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cast,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Casting to ${castDeviceName ?: "TV"}",
                                            color = colors.text,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "• Stop",
                                            color = colors.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { onStopCasting() },
                                        )
                                    }
                                }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Fixed 68x68 box for ALL 3 buttons so their icons align on the EXACT same horizontal axis
                                CenterStepButton(
                                    icon = PurePlayerIcons.BackwardChevrons,
                                    stepLabel = "-10",
                                    contentDescription = "Back 10 seconds",
                                    onClick = { if (isCasting) onCastSeekBy(-10_000L) else queueSeekStep(-1) },
                                )

                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            if (isCasting) {
                                                onCastPlayPause()
                                            } else if (state.ended) {
                                                controller.replay()
                                            } else {
                                                controller.togglePlayPause()
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val showPauseIcon = if (isCasting) castIsPlaying else state.isPlaying
                                    Icon(
                                        imageVector = when {
                                            !isCasting && state.ended -> Icons.Default.Replay
                                            showPauseIcon -> PurePlayerIcons.Pause
                                            else -> PurePlayerIcons.Play
                                        },
                                        contentDescription = if (showPauseIcon) "Pause" else "Play",
                                        tint = colors.text.copy(alpha = 0.9f),
                                        modifier = Modifier.size(38.dp),
                                    )
                                }

                                CenterStepButton(
                                    icon = PurePlayerIcons.ForwardChevrons,
                                    stepLabel = "+10",
                                    contentDescription = "Forward 10 seconds",
                                    onClick = { if (isCasting) onCastSeekBy(10_000L) else queueSeekStep(1) },
                                )
                            }
                            }
                        }
                    }
                }

                // Bottom Sleek Seekbar + Times (hidden while casting)
                if (!isCasting) {
                    SleekSeekBar(
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        isScrubbing = isScrubbing,
                        scrubPositionMs = scrubPositionMs,
                        onScrubStart = { pos ->
                            isScrubbing = true
                            scrubPositionMs = pos
                        },
                        onScrubMove = { pos ->
                            scrubPositionMs = pos
                        },
                        onScrubEnd = { pos ->
                            isScrubbing = false
                            controller.seekToMs(pos.toLong())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                                )
                            )
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                    )
                }
            }
        }

        if (pauseMetadata != null) {
            PauseDetailsOverlay(
                metadata = pauseMetadata,
                visible = showPauseDetails,
                isTv = false,
                onDismiss = {
                    showPauseDetails = false
                    controlsVisible = true
                },
            )
        }

        activeTimedAction?.let { action ->
            SkipTimedButton(
                label = action.label,
                visible = true,
                isTv = false,
                onPress = {
                    action.onPress(controller)
                    dismissedActionId = action.id
                },
                onDismiss = { dismissedActionId = action.id },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(end = 16.dp, bottom = if (controlsVisible) 68.dp else 20.dp),
            )
        }
    }
}

@Composable
private fun CenterStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    stepLabel: String,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = PurePlayerColors.current
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = colors.text.copy(alpha = 0.85f),
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = stepLabel,
                color = colors.text.copy(alpha = 0.82f),
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            )
        }
    }
}

@Composable
private fun SleekSeekBar(
    positionMs: Long,
    durationMs: Long?,
    isScrubbing: Boolean,
    scrubPositionMs: Float,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PurePlayerColors.current
    val dur = (durationMs ?: 0L).coerceAtLeast(1L).toFloat()
    val displayedMs = if (isScrubbing) scrubPositionMs else positionMs.toFloat()
    val progress = (displayedMs / dur).coerceIn(0f, 1f)
    var barWidthPx by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val latestDur by rememberUpdatedState(dur)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubMove by rememberUpdatedState(onScrubMove)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        down.consume()
                        val w = barWidthPx.coerceAtLeast(1f)
                        var latestMs = ((down.position.x / w).coerceIn(0f, 1f)) * latestDur
                        latestOnScrubStart(latestMs)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                latestOnScrubEnd(latestMs)
                                break
                            }
                            change.consume()
                            val currentW = barWidthPx.coerceAtLeast(1f)
                            latestMs = ((change.position.x / currentW).coerceIn(0f, 1f)) * latestDur
                            latestOnScrubMove(latestMs)
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (isScrubbing) {
                val labelWidthPx = with(density) { 80.dp.toPx() }
                val xOffset = ((barWidthPx * progress) - labelWidthPx / 2f)
                    .coerceIn(0f, (barWidthPx - labelWidthPx).coerceAtLeast(0f))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(xOffset.toInt(), -with(density) { 28.dp.roundToPx() }) }
                        .width(80.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xF00A0A0A))
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = formatPlaybackTime(displayedMs.toLong()),
                        color = colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.border),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(colors.accent)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPlaybackTime(displayedMs.toLong()),
                color = colors.muted,
                fontSize = 12.sp,
            )
            Text(
                text = if (durationMs == null) "--:--" else formatPlaybackTime(durationMs),
                color = colors.muted,
                fontSize = 12.sp,
            )
        }
    }
}
