package com.pureplayer

import android.view.LayoutInflater
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pureplayer.cast.PurePlayerCastManager
import com.pureplayer.theme.LocalPurePlayerColors
import com.pureplayer.theme.PurePlayerPalette
import com.pureplayer.theme.PurePlayerTheme
import com.pureplayer.ui.MobilePlayerOverlay
import com.pureplayer.ui.PauseMetadata
import com.pureplayer.ui.PlaybackOrientationEffect
import com.pureplayer.ui.PosterLoadingOverlay
import com.pureplayer.ui.PureSkipIntro
import com.pureplayer.ui.PureTimedAction
import com.pureplayer.ui.ResizeModeLabel
import com.pureplayer.ui.TrackSettingsMode
import com.pureplayer.ui.TrackSettingsSheet
import com.pureplayer.ui.TvPlayerOverlay
import com.pureplayer.ui.rememberBrightnessController

/**
 * PurePlayerView - Full adaptive Phone + TV video player surface and overlay.
 * Uses Media3 `PlayerView` with `SURFACE_TYPE_SURFACE_VIEW` for smooth 4K/Dolby Vision playback.
 */
@OptIn(UnstableApi::class)
@Composable
fun PurePlayerView(
    controller: PurePlayerController,
    title: String = "",
    subtitle: String = "",
    @DrawableRes posterResId: Int? = null,
    posterUrl: String? = null,
    showPosterAccentBar: Boolean = true,
    hideBackButton: Boolean = controller.isTv,
    pauseMetadata: PauseMetadata? = null,
    autoRotate: Boolean = true,
    skipIntro: PureSkipIntro? = null,
    timedActions: List<PureTimedAction> = emptyList(),
    introStartSec: Double? = null,
    introEndSec: Double? = null,
    creditsStartSec: Double? = null,
    hasPreviousEpisode: Boolean = false,
    hasNextEpisode: Boolean = false,
    maxHoldSeekRatePerSec: Float = 240f,
    colors: PurePlayerPalette = LocalPurePlayerColors.current,
    castManager: PurePlayerCastManager? = null,
    onCastClick: (() -> Unit)? = null,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PurePlayerTheme(colors = colors) {
    val context = LocalContext.current
    val state by controller.state.collectAsState()
    val isTv = controller.isTv

    val castAvailable by (castManager?.castAvailable?.collectAsState()
        ?: remember { mutableStateOf(false) })
    val isCasting by (castManager?.isCasting?.collectAsState()
        ?: remember { mutableStateOf(false) })

    var resizeMode by remember { mutableStateOf(ResizeModeLabel.FIT) }
    var activeSettingsMode by remember { mutableStateOf<TrackSettingsMode?>(null) }
    var hasStarted by remember(controller) { mutableStateOf(false) }

    LaunchedEffect(state.playbackState, state.isPlaying, state.positionMs, state.durationMs) {
        if (state.playbackState == PurePlaybackState.READY ||
            state.isPlaying ||
            state.positionMs > 0L ||
            (state.durationMs ?: 0L) > 0L
        ) {
            hasStarted = true
        }
    }

    val isInitialPosterLoading = !hasStarted &&
        (state.playbackState == PurePlaybackState.LOADING || state.playbackState == PurePlaybackState.IDLE) &&
        (posterResId != null || !posterUrl.isNullOrBlank())

    val (brightness, updateBrightness) = rememberBrightnessController(enabled = !isTv)
    PlaybackOrientationEffect(
        isTv = isTv,
        autoRotate = autoRotate,
        videoWidth = state.videoWidth,
        videoHeight = state.videoHeight,
    )

    DisposableEffect(controller) {
        onDispose {
            controller.saveProgress("exit")
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setKeepContentOnPlayerReset(true)
                    // Use SurfaceView for 4K/Dolby Vision hardware decoding
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    player = controller.exoPlayer
                }
            },
            update = { view ->
                view.player = controller.exoPlayer
                view.resizeMode = when (resizeMode) {
                    ResizeModeLabel.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    ResizeModeLabel.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    ResizeModeLabel.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (isInitialPosterLoading) {
            PosterLoadingOverlay(
                posterResId = posterResId,
                posterUrl = posterUrl,
                title = title,
                subtitle = subtitle,
                showPosterAccentBar = showPosterAccentBar,
                hideBackButton = hideBackButton,
                isTv = isTv,
                onBack = onExit,
            )
        } else if (isTv) {
            TvPlayerOverlay(
                controller = controller,
                state = state,
                title = title,
                subtitle = subtitle,
                pauseMetadata = pauseMetadata,
                skipIntro = skipIntro,
                timedActions = timedActions,
                introStartSec = introStartSec,
                introEndSec = introEndSec,
                creditsStartSec = creditsStartSec,
                hasPreviousEpisode = hasPreviousEpisode,
                hasNextEpisode = hasNextEpisode,
                isSettingsOpen = activeSettingsMode != null,
                maxHoldSeekRatePerSec = maxHoldSeekRatePerSec,
                onOpenSettings = { activeSettingsMode = it },
                onExit = onExit,
            )
        } else {
            MobilePlayerOverlay(
                controller = controller,
                state = state,
                title = title,
                subtitle = subtitle,
                pauseMetadata = pauseMetadata,
                brightness = brightness,
                onBrightnessChange = updateBrightness,
                resizeMode = resizeMode,
                onCycleResizeMode = {
                    resizeMode = when (resizeMode) {
                        ResizeModeLabel.FIT -> ResizeModeLabel.FILL
                        ResizeModeLabel.FILL -> ResizeModeLabel.ZOOM
                        ResizeModeLabel.ZOOM -> ResizeModeLabel.FIT
                    }
                },
                castAvailable = castAvailable,
                isCasting = isCasting,
                onCastClick = { onCastClick?.invoke() },
                skipIntro = skipIntro,
                timedActions = timedActions,
                introStartSec = introStartSec,
                introEndSec = introEndSec,
                creditsStartSec = creditsStartSec,
                hasPreviousEpisode = hasPreviousEpisode,
                hasNextEpisode = hasNextEpisode,
                onOpenSettings = { activeSettingsMode = it },
                onExit = onExit,
            )
        }

        activeSettingsMode?.let { mode ->
            TrackSettingsSheet(
                mode = mode,
                state = state,
                isTv = isTv,
                onSelectAudio = { controller.selectAudio(it) },
                onSelectSubtitle = { controller.selectSubtitle(it) },
                onSelectQuality = { controller.selectVideoQuality(it) },
                onSelectSpeed = { controller.setPlaybackRate(it) },
                onDismiss = { activeSettingsMode = null },
            )
        }
    }
    }
}
