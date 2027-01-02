package com.pureplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

/**
 * TV D-pad overlay matching `PurePlayer.tsx` — glowing radial-gradient focus selector,
 * burst D-pad left/right seek (`-10s`, `-20s`...), aligned transport icons, and PauseDetailsOverlay.
 */
@Composable
fun TvPlayerOverlay(
    controller: PurePlayerController,
    state: PurePlayerState,
    title: String,
    subtitle: String,
    pauseMetadata: PauseMetadata?,
    skipIntro: PureSkipIntro? = null,
    timedActions: List<PureTimedAction> = emptyList(),
    introStartSec: Double?,
    introEndSec: Double?,
    creditsStartSec: Double?,
    hasPreviousEpisode: Boolean,
    hasNextEpisode: Boolean,
    isSettingsOpen: Boolean = false,
    maxHoldSeekRatePerSec: Float = 120f,
    useMaterial3: Boolean = true,
    onOpenSettings: (TrackSettingsMode) -> Unit,
    onExit: () -> Unit,
) {
    val colors = PurePlayerColors.current
    val scope = rememberCoroutineScope()
    var controlsVisible by remember { mutableStateOf(false) }
    var showPauseDetails by remember { mutableStateOf(false) }
    var pauseActivity by remember { mutableIntStateOf(0) }
    var controlsActivity by remember { mutableIntStateOf(0) }

    var pendingTargetMs by remember { mutableStateOf<Long?>(null) }
    var seekBaseMs by remember { mutableLongStateOf(0L) }
    var seekFeedback by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var seekCommitJob by remember { mutableStateOf<Job?>(null) }
    var holdArmJob by remember { mutableStateOf<Job?>(null) }
    var holdJob by remember { mutableStateOf<Job?>(null) }
    var holdDirection by remember { mutableStateOf<Int?>(null) }

    var dismissedActionId by remember { mutableStateOf<String?>(null) }
    val activeTimedAction = if (!showPauseDetails && pendingTargetMs == null) {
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

    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val latestState by rememberUpdatedState(state)

    fun queueSeekStep(direction: Int, distanceMs: Long = 10_000L, armCommit: Boolean = true) {
        val curPos = latestState.positionMs
        val dur = latestState.durationMs
        if (pendingTargetMs == null) seekBaseMs = curPos
        val rawNext = (pendingTargetMs ?: curPos) + direction * distanceMs
        val next = if (dur != null && dur > 0L) rawNext.coerceIn(0L, dur) else rawNext.coerceAtLeast(0L)
        pendingTargetMs = next

        val deltaMs = next - seekBaseMs
        val feedbackDir = if (deltaMs == 0L) direction else if (deltaMs < 0L) -1 else 1
        val secs = (abs(deltaMs) / 1000.0).roundToInt()
        seekFeedback = feedbackDir to secs

        seekCommitJob?.cancel()
        if (armCommit) {
            seekCommitJob = scope.launch {
                delay(360L)
                pendingTargetMs?.let { controller.seekToMs(it) }
                pendingTargetMs = null
                seekFeedback = null
            }
        }
    }

    fun startHoldSeek(direction: Int) {
        holdArmJob?.cancel()
        holdArmJob = null
        if (holdJob != null) return
        holdDirection = direction
        seekCommitJob?.cancel()
        queueSeekStep(direction, 10_000L, armCommit = false)
        holdJob = scope.launch {
            var heldSeconds = 0f
            val tickMs = 125L
            while (true) {
                delay(tickMs)
                heldSeconds += tickMs / 1000f
                val speed = minOf(maxHoldSeekRatePerSec.coerceAtLeast(16f), 16f + heldSeconds * 32f)
                val stepMs = (speed * tickMs).toLong()
                queueSeekStep(direction, stepMs, armCommit = false)
            }
        }
    }

    fun stopHoldSeekAndCommit() {
        holdArmJob?.cancel()
        holdArmJob = null
        holdJob?.cancel()
        holdJob = null
        holdDirection = null
        seekCommitJob?.cancel()
        pendingTargetMs?.let { controller.seekToMs(it) }
        pendingTargetMs = null
        seekFeedback = null
    }

    // Timed action evaluation handled by resolveActiveTimedAction above

    LaunchedEffect(Unit) {
        try {
            rootFocus.requestFocus()
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(controlsVisible, state.isPlaying, controlsActivity) {
        if (controlsVisible && state.isPlaying) {
            delay(4000)
            controlsVisible = false
        }
    }

    val canShowPauseDetails = !state.isPlaying && !state.isBuffering &&
        state.playbackState != PurePlaybackState.LOADING &&
        !state.ended && state.error == null && pauseMetadata != null && pendingTargetMs == null

    LaunchedEffect(canShowPauseDetails, pauseActivity) {
        if (canShowPauseDetails) {
            delay(3500)
            showPauseDetails = true
        } else {
            showPauseDetails = false
        }
    }

    val isLoading = state.isBuffering || state.playbackState == PurePlaybackState.LOADING

    LaunchedEffect(controlsVisible, showPauseDetails, isLoading, isSettingsOpen) {
        if (isSettingsOpen) return@LaunchedEffect
        if (!controlsVisible && !showPauseDetails) {
            try {
                rootFocus.requestFocus()
            } catch (_: Exception) {
            }
        } else if (controlsVisible && !showPauseDetails && !isLoading) {
            try {
                playPauseFocus.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val isSeekKey = event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                val dir = if (event.key == Key.DirectionLeft) -1 else if (event.key == Key.DirectionRight) 1 else null

                if (event.type == KeyEventType.KeyDown) {
                    if (controlsVisible && state.isPlaying) controlsActivity++
                    if (canShowPauseDetails && !showPauseDetails) pauseActivity++

                    // Holding D-pad Left/Right -> accelerating seek (even when overlay is visible)
                    if (isSeekKey && dir != null && !showPauseDetails) {
                        if (controlsVisible) {
                            if (event.nativeKeyEvent.repeatCount > 0 || holdJob != null) {
                                startHoldSeek(dir)
                                return@onPreviewKeyEvent true
                            }
                            if (holdArmJob == null) {
                                holdArmJob = scope.launch {
                                    delay(320L)
                                    startHoldSeek(dir)
                                }
                            }
                            return@onPreviewKeyEvent false
                        } else {
                            if (event.nativeKeyEvent.repeatCount > 0) {
                                startHoldSeek(dir)
                            } else if (holdArmJob == null && holdJob == null) {
                                holdArmJob = scope.launch {
                                    delay(320L)
                                    startHoldSeek(dir)
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                    }
                    return@onPreviewKeyEvent false
                }

                if (event.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false

                holdArmJob?.cancel()
                holdArmJob = null
                if (isSeekKey && holdDirection == dir && holdJob != null) {
                    stopHoldSeekAndCommit()
                    return@onPreviewKeyEvent true
                }

                if (controlsVisible && state.isPlaying) controlsActivity++
                if (canShowPauseDetails && !showPauseDetails) pauseActivity++

                when (event.key) {
                    Key.Back -> {
                        when {
                            showPauseDetails -> {
                                showPauseDetails = false
                                controlsVisible = true
                                pauseActivity++
                                true
                            }
                            controlsVisible -> {
                                controlsVisible = false
                                true
                            }
                            else -> {
                                onExit()
                                true
                            }
                        }
                    }
                    Key.MediaPlayPause -> {
                        if (state.ended) controller.replay() else controller.togglePlayPause()
                        controlsVisible = true
                        true
                    }
                    Key.DirectionLeft -> {
                        if (!controlsVisible && !showPauseDetails) {
                            queueSeekStep(-1)
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionRight -> {
                        if (!controlsVisible && !showPauseDetails) {
                            queueSeekStep(1)
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (!controlsVisible && !showPauseDetails && activeTimedAction == null) {
                            controlsVisible = true
                            try {
                                playPauseFocus.requestFocus()
                            } catch (_: Exception) {
                            }
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (!controlsVisible && !showPauseDetails) {
                            controlsVisible = true
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
    ) {
        if (isLoading && !controlsVisible && !showPauseDetails) {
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
        } else if (state.error != null && !controlsVisible && !showPauseDetails) {
            Text(
                text = state.error,
                color = colors.error,
                fontSize = 16.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 48.dp),
            )
        }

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
                        modifier = Modifier.size(30.dp),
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

        if (controlsVisible && !showPauseDetails) {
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
                        .align(Alignment.TopStart)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                            )
                        )
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        Text(
                            text = title,
                            color = colors.text,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                color = colors.muted,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasPreviousEpisode) {
                            TvIconControl(
                                icon = PurePlayerIcons.Previous,
                                contentDescription = "Previous",
                                buttonSize = 44.dp,
                                iconSize = 22.dp,
                                onClick = { controller.previousEpisode() },
                            )
                        }
                        if (hasNextEpisode) {
                            TvIconControl(
                                icon = PurePlayerIcons.Next,
                                contentDescription = "Next",
                                buttonSize = 44.dp,
                                iconSize = 22.dp,
                                onClick = { controller.nextEpisode() },
                            )
                        }
                        TvIconControl(
                            icon = PurePlayerIcons.Subtitles,
                            contentDescription = "Subtitles",
                            buttonSize = 44.dp,
                            iconSize = 22.dp,
                            onClick = { onOpenSettings(TrackSettingsMode.SUBTITLES) },
                        )
                        if (state.audioTracks.size > 1) {
                            TvIconControl(
                                icon = PurePlayerIcons.Audio,
                                contentDescription = "Audio",
                                buttonSize = 44.dp,
                                iconSize = 22.dp,
                                onClick = { onOpenSettings(TrackSettingsMode.AUDIO) },
                            )
                        }
                        if (state.videoQualities.size > 1) {
                            TvIconControl(
                                icon = PurePlayerIcons.Quality,
                                contentDescription = "Video quality",
                                buttonSize = 44.dp,
                                iconSize = 22.dp,
                                onClick = { onOpenSettings(TrackSettingsMode.QUALITY) },
                            )
                        }
                        TvIconControl(
                            icon = PurePlayerIcons.Speed,
                            contentDescription = "Playback speed",
                            buttonSize = 44.dp,
                            iconSize = 22.dp,
                            onClick = { onOpenSettings(TrackSettingsMode.SPEED) },
                        )
                    }
                }

                // Center: loading spinner OR error OR glowing D-pad transport controls
                Box(
                    modifier = Modifier.align(Alignment.Center),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading -> {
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
                                fontSize = 16.sp,
                                modifier = Modifier.padding(horizontal = 48.dp),
                            )
                        }
                        else -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(26.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TvIconControl(
                                    icon = PurePlayerIcons.BackwardChevrons,
                                    contentDescription = "Back 10s",
                                    stepLabel = "-10",
                                    buttonSize = 64.dp,
                                    iconSize = 24.dp,
                                    onClick = { queueSeekStep(-1) },
                                )
                                TvIconControl(
                                    icon = when {
                                        state.ended -> Icons.Default.Replay
                                        state.isPlaying -> PurePlayerIcons.Pause
                                        else -> PurePlayerIcons.Play
                                    },
                                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                                    isPrimary = true,
                                    autoFocus = true,
                                    buttonSize = 68.dp,
                                    iconSize = 36.dp,
                                    focusRequester = playPauseFocus,
                                    onClick = {
                                        if (state.ended) controller.replay() else controller.togglePlayPause()
                                    },
                                )
                                TvIconControl(
                                    icon = PurePlayerIcons.ForwardChevrons,
                                    contentDescription = "Forward 10s",
                                    stepLabel = "+10",
                                    buttonSize = 64.dp,
                                    iconSize = 24.dp,
                                    onClick = { queueSeekStep(1) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Sleek 4dp Seekbar + Times + Scrub Time Pill (shown when controls open OR while TV D-pad seeking)
        AnimatedVisibility(
            visible = (controlsVisible || pendingTargetMs != null) && !showPauseDetails,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            val dur = (state.durationMs ?: 0L).coerceAtLeast(1L).toFloat()
            val displayedMs = pendingTargetMs ?: state.positionMs
            val fraction = (displayedMs.toFloat() / dur).coerceIn(0f, 1f)
            var barWidthPx by remember { mutableStateOf(1f) }
            val density = LocalDensity.current

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) },
                ) {
                    if (pendingTargetMs != null && barWidthPx > 1f) {
                        val labelWidthPx = with(density) { 80.dp.toPx() }
                        val xOffset = ((barWidthPx * fraction) - labelWidthPx / 2f)
                            .coerceIn(0f, (barWidthPx - labelWidthPx).coerceAtLeast(0f))
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(xOffset.toInt(), -with(density) { 34.dp.roundToPx() }) }
                                .width(80.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xF00A0A0A))
                                .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = formatPlaybackTime(displayedMs),
                                color = colors.text,
                                fontSize = 14.sp,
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
                                .fillMaxWidth(fraction)
                                .background(colors.accent)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatPlaybackTime(displayedMs),
                        color = colors.muted,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = if (state.durationMs == null) "--:--" else formatPlaybackTime(state.durationMs),
                        color = colors.muted,
                        fontSize = 14.sp,
                    )
                }
            }
        }

        if (pauseMetadata != null) {
            PauseDetailsOverlay(
                metadata = pauseMetadata,
                visible = showPauseDetails,
                isTv = true,
                onDismiss = {
                    showPauseDetails = false
                    controlsVisible = true
                    pauseActivity++
                },
            )
        }

        activeTimedAction?.let { action ->
            SkipTimedButton(
                label = action.label,
                visible = true,
                isTv = true,
                onPress = {
                    action.onPress(controller)
                    dismissedActionId = action.id
                },
                onDismiss = { dismissedActionId = action.id },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(end = 24.dp, bottom = if (controlsVisible) 86.dp else 24.dp),
            )
        }
    }
}

/**
 * Glowing D-pad focus selector matching `IconButton` in `PurePlayer.tsx`:
 * Soft radial-gradient accent glow (`#84BCFF`) + scale (`1.16x` / `1.18x`) with NO hard circle border.
 */
@Composable
private fun TvIconControl(
    icon: ImageVector,
    contentDescription: String,
    stepLabel: String? = null,
    isPrimary: Boolean = false,
    autoFocus: Boolean = false,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val colors = PurePlayerColors.current
    var focused by remember { mutableStateOf(false) }
    val internalFocus = remember { focusRequester ?: FocusRequester() }
    val scale = if (focused) (if (isPrimary) 1.18f else 1.16f) else 1f
    val tint = if (focused) colors.accent else Color.White.copy(alpha = 0.85f)

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            try {
                internalFocus.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = Modifier
            .size(buttonSize)
            .scale(scale)
            .then(
                if (focused) {
                    Modifier.background(
                        Brush.radialGradient(
                            0f to colors.accent.copy(alpha = 0.65f),
                            0.5f to colors.accent.copy(alpha = 0.28f),
                            1f to Color.Transparent,
                        )
                    )
                } else {
                    Modifier
                }
            )
            .focusRequester(internalFocus)
            .onFocusChanged { focused = it.hasFocus }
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
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
            if (stepLabel != null) {
                Text(
                    text = stepLabel,
                    color = if (focused) colors.accent else Color.White.copy(alpha = 0.82f),
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                )
            }
        }
    }
}
