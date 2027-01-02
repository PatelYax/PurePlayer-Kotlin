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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
    maxHoldSeekRatePerSec: Float = 120f,
    useMaterial3: Boolean = true,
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
    val castDeviceName by (castManager?.connectedDeviceName?.collectAsState()
        ?: remember { mutableStateOf<String?>(null) })
    val castIsPlaying by (castManager?.castIsPlaying?.collectAsState()
        ?: remember { mutableStateOf(true) })
    val castAudioTracks by (castManager?.castAudioTracks?.collectAsState()
        ?: remember { mutableStateOf(emptyList()) })
    val castSubtitleTracks by (castManager?.castSubtitleTracks?.collectAsState()
        ?: remember { mutableStateOf(emptyList()) })

    // Pause local playback when the phone screen locks or app goes to background (unless casting)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && castManager?.isCasting?.value != true) {
                controller.saveProgress("background")
                controller.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var resizeMode by remember { mutableStateOf(ResizeModeLabel.FIT) }
    var activeSettingsMode by remember { mutableStateOf<TrackSettingsMode?>(null) }
    var hasStarted by remember(controller, posterUrl, subtitle) { mutableStateOf(false) }

    LaunchedEffect(state.playbackState, state.isPlaying) {
        if (state.playbackState == PurePlaybackState.READY || state.isPlaying) {
            hasStarted = true
        }
    }

    LaunchedEffect(state.playbackState, state.error, state.isFatalUnsupported) {
        if (state.isFatalUnsupported || (!hasStarted && state.playbackState == PurePlaybackState.ERROR)) {
            val msg = state.error ?: "Selected audio/video format is not supported on this device."
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
            onExit()
        }
    }

    val isInitialPosterLoading = !isCasting && !hasStarted &&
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
                val isEmu = android.os.Build.FINGERPRINT.contains("generic", true) ||
                    android.os.Build.FINGERPRINT.contains("emulator", true) ||
                    android.os.Build.BRAND.contains("generic", true) ||
                    android.os.Build.DEVICE.contains("generic", true) ||
                    android.os.Build.PRODUCT.contains("sdk", true) ||
                    android.os.Build.PRODUCT.contains("emulator", true) ||
                    android.os.Build.MANUFACTURER.contains("Genymotion", true) ||
                    android.os.Build.MODEL.contains("Emulator", true) ||
                    android.os.Build.MODEL.contains("Android SDK built for", true) ||
                    android.os.Build.HARDWARE.contains("goldfish", true) ||
                    android.os.Build.HARDWARE.contains("ranchu", true) ||
                    android.os.Build.HARDWARE.contains("vbox", true) ||
                    android.os.Build.HARDWARE.contains("ttVM", true)
                val playerView = if (isEmu) {
                    android.view.LayoutInflater.from(ctx)
                        .inflate(R.layout.pureplayer_texture_player_view, null, false) as PlayerView
                } else {
                    PlayerView(ctx)
                }
                playerView.apply {
                    useController = false
                    setKeepContentOnPlayerReset(false)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    player = controller.exoPlayer
                }
            },
            update = { view ->
                if (view.player !== controller.exoPlayer) {
                    view.player = controller.exoPlayer
                }
                val targetResize = when (resizeMode) {
                    ResizeModeLabel.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    ResizeModeLabel.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    ResizeModeLabel.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                if (view.resizeMode != targetResize) {
                    view.resizeMode = targetResize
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
                useMaterial3 = useMaterial3,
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
                onSetResizeMode = { resizeMode = it },
                castAvailable = castAvailable,
                isCasting = isCasting,
                castDeviceName = castDeviceName,
                castIsPlaying = castIsPlaying,
                castAudioCount = castAudioTracks.size,
                castSubtitleCount = castSubtitleTracks.size,
                onCastPlayPause = { castManager?.togglePlayPause() },
                onCastSeekBy = { deltaMs -> castManager?.seekBy(deltaMs) },
                onStopCasting = {
                    val (pos, _) = castManager?.getProgressSnapshot() ?: (0L to 0L)
                    castManager?.stopCasting()
                    if (pos > 0L) controller.seekToMs(pos)
                    controller.play()
                },
                useMaterial3 = useMaterial3,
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
                castMode = isCasting,
                castAudioTracks = castAudioTracks,
                castSubtitleTracks = castSubtitleTracks,
                onSelectCastAudio = { castManager?.selectCastAudioTrack(it) },
                onSelectCastSubtitle = { castManager?.selectCastSubtitleTrack(it) },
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
