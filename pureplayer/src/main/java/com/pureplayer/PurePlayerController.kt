package com.pureplayer

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.pureplayer.theme.isTvDevice
import com.pureplayer.tracks.PreferredTracks
import com.pureplayer.tracks.PureTrackInfo
import com.pureplayer.tracks.TrackSelectionHelper
import com.pureplayer.tracks.VideoQualityOption
import com.pureplayer.utils.PurePlayerMkvFixer
import com.pureplayer.utils.VideoUrlParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class PurePlaybackState {
    IDLE,
    LOADING,
    READY,
    ERROR,
}

data class PlaybackSnapshot(
    val positionMs: Long,
    val durationMs: Long?,
    val ended: Boolean,
)

data class PurePlayerState(
    val playbackState: PurePlaybackState = PurePlaybackState.IDLE,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val playbackRate: Float = 1f,
    val audioTracks: List<PureTrackInfo> = emptyList(),
    val subtitleTracks: List<PureTrackInfo> = emptyList(),
    val selectedAudioTrack: PureTrackInfo? = null,
    val selectedSubtitleTrack: PureTrackInfo? = null,
    val videoQualities: List<Int> = emptyList(),
    val selectedQuality: VideoQualityOption = VideoQualityOption.Auto,
    val isHdr: Boolean = false,
    val error: String? = null,
    val isFatalUnsupported: Boolean = false,
)

/**
 * PurePlayerController - Media3 ExoPlayer engine matching `usePurePlayer.ts`.
 *
 * Uses custom `DefaultLoadControl` (96 MB TV / 128 MB Mobile, 15s min / 50s max buffer,
 * 1.5s playback start / 3s rebuffer threshold, 10s back-buffer) for smooth 4K Remux &
 * Dolby Vision playback, custom HTTP headers, track selection, `initialPositionMs` resume,
 * 15s checkpoints, and IntroDB / episode callbacks.
 */
@OptIn(UnstableApi::class)
class PurePlayerController(
    private val context: Context,
    val isTv: Boolean = isTvDevice(context),
    private val onCheckpoint: ((PlaybackSnapshot) -> Unit)? = null,
    private val onSaveProgress: ((reason: String, snapshot: PlaybackSnapshot) -> Unit)? = null,
    private val onTracksChanged: ((selectedAudio: PureTrackInfo?, selectedSubtitle: PureTrackInfo?, quality: VideoQualityOption) -> Unit)? = null,
    private val onNextEpisode: ((PurePlayerController) -> Unit)? = null,
    private val onPreviousEpisode: ((PurePlayerController) -> Unit)? = null,
    var nextEpisodeUrl: String? = null,
    var previousEpisodeUrl: String? = null,
) {
    companion object {
        const val TV_BUFFER_BYTES = 96 * 1024 * 1024
        const val MOBILE_BUFFER_BYTES = 128 * 1024 * 1024
        const val MIN_BUFFER_DURATION_MS = 15_000
        const val MAX_BUFFER_DURATION_MS = 50_000
        const val PLAYBACK_BUFFER_MS = 1_500
        const val REBUFFER_MS = 3_000
        const val CHECKPOINT_INTERVAL_MS = 15_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var lastCheckpointMs = 0L
    private var preferredTracksApplied = false
    private var pendingPreferredTracks: PreferredTracks? = null
    private var pendingInitialPositionMs: Long = 0L
    private var initialSeekApplied = false

    private var lastGoodAudio: PureTrackInfo? = null
    private var lastGoodQuality: VideoQualityOption = VideoQualityOption.Auto
    private var pendingRevertJob: Job? = null
    private var pendingPrevAudio: PureTrackInfo? = null
    private var pendingPrevQuality: VideoQualityOption? = null
    private var hasPendingRevert = false

    private fun armTrackRevert(
        prevAudio: PureTrackInfo? = null,
        prevQuality: VideoQualityOption? = null,
        onConfirmed: () -> Unit,
    ) {
        pendingRevertJob?.cancel()
        pendingPrevAudio = prevAudio
        pendingPrevQuality = prevQuality
        hasPendingRevert = true
        pendingRevertJob = scope.launch {
            delay(4000L)
            hasPendingRevert = false
            pendingPrevAudio = null
            pendingPrevQuality = null
            onConfirmed()
        }
    }

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun getSystemVolumeFraction(): Float {
        if (isTv || audioManager == null) return exoPlayer.volume
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return cur.toFloat() / max.toFloat()
    }

    private val _state = MutableStateFlow(PurePlayerState())
    val state: StateFlow<PurePlayerState> = _state.asStateFlow()

    var currentUri: String? = null
        private set
    var currentHeaders: Map<String, String> = emptyMap()
        private set

    private val httpDataSourceFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent(Util.getUserAgent(context, "PurePlayer"))
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
    }

    val exoPlayer: ExoPlayer = buildExoPlayer()

    private val mediaSession: MediaSession? = runCatching {
        MediaSession.Builder(context.applicationContext, exoPlayer)
            .setId("pureplayer_${System.identityHashCode(this)}")
            .build()
    }.getOrNull()

    private fun buildExoPlayer(): ExoPlayer {
        val targetBytes = if (isTv) TV_BUFFER_BYTES else MOBILE_BUFFER_BYTES
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(androidx.media3.exoplayer.upstream.DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                MIN_BUFFER_DURATION_MS,
                MAX_BUFFER_DURATION_MS,
                PLAYBACK_BUFFER_MS,
                REBUFFER_MS,
            )
            .setBackBuffer(10_000, true)
            .setTargetBufferBytes(targetBytes)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val isEmu = android.os.Build.FINGERPRINT.contains("generic", true) ||
            android.os.Build.FINGERPRINT.contains("emulator", true) ||
            android.os.Build.HARDWARE.contains("goldfish", true) ||
            android.os.Build.HARDWARE.contains("ranchu", true) ||
            android.os.Build.MODEL.contains("Emulator", true) ||
            android.os.Build.MODEL.contains("Android SDK built for", true)
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .apply {
                if (isEmu) {
                    setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(
                            mimeType,
                            requiresSecureDecoder,
                            requiresTunnelingDecoder,
                        )
                        all.filter { !it.name.contains("goldfish", ignoreCase = true) }.ifEmpty { all }
                    }
                }
            }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                setSeekParameters(SeekParameters.PREVIOUS_SYNC)
                setWakeMode(C.WAKE_MODE_NETWORK)
            }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val mapped = when (playbackState) {
                Player.STATE_IDLE -> PurePlaybackState.IDLE
                Player.STATE_BUFFERING -> PurePlaybackState.LOADING
                Player.STATE_READY -> PurePlaybackState.READY
                Player.STATE_ENDED -> PurePlaybackState.READY
                else -> PurePlaybackState.IDLE
            }
            val isBuffering = playbackState == Player.STATE_BUFFERING
            val isEnded = playbackState == Player.STATE_ENDED
            val dur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 }

            if (playbackState == Player.STATE_READY && !initialSeekApplied && pendingInitialPositionMs > 0) {
                initialSeekApplied = true
                if (kotlin.math.abs(exoPlayer.currentPosition - pendingInitialPositionMs) > 5_000L) {
                    exoPlayer.seekTo(pendingInitialPositionMs)
                }
            }

            _state.update {
                val nextPlaybackState = if (mapped == PurePlaybackState.IDLE && it.playbackState == PurePlaybackState.ERROR) {
                    PurePlaybackState.ERROR
                } else {
                    mapped
                }
                it.copy(
                    playbackState = nextPlaybackState,
                    isBuffering = if (nextPlaybackState == PurePlaybackState.ERROR) false else isBuffering,
                    ended = isEnded,
                    durationMs = dur ?: it.durationMs,
                )
            }

            if (isEnded) {
                saveProgress("ended")
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (!isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                saveProgress("pause")
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update {
                it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audios = TrackSelectionHelper.getAudioTracks(tracks)
            val subs = TrackSelectionHelper.getSubtitleTracks(tracks)
            val heights = TrackSelectionHelper.getVideoHeights(tracks)

            val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
            val hasUnsupportedVideoOnly = videoGroups.isNotEmpty() && videoGroups.none { g ->
                (0 until g.length).any { idx -> g.isTrackSupported(idx) }
            }
            val hasUnsupportedAudioOnly = audios.isNotEmpty() && audios.none { it.isSupported }
            if (hasUnsupportedVideoOnly || hasUnsupportedAudioOnly) {
                val msg = when {
                    hasUnsupportedVideoOnly && hasUnsupportedAudioOnly -> "Video and audio formats are not supported on this device."
                    hasUnsupportedVideoOnly -> "No supported video track available on this device."
                    else -> "No supported audio channel available on this device."
                }
                exoPlayer.stop()
                _state.update {
                    it.copy(
                        playbackState = PurePlaybackState.ERROR,
                        isBuffering = false,
                        error = msg,
                        isFatalUnsupported = true,
                    )
                }
                return
            }

            if (!preferredTracksApplied && (audios.isNotEmpty() || subs.isNotEmpty() || heights.isNotEmpty())) {
                preferredTracksApplied = true
                applyPreferredTracks(audios, subs, heights)
            }

            val hdrActive = videoGroups.any { g ->
                (0 until g.length).any { idx ->
                    val ct = g.getTrackFormat(idx).colorInfo?.colorTransfer
                    (g.isTrackSelected(idx) || g.isSelected) &&
                        (ct == C.COLOR_TRANSFER_ST2084 || ct == C.COLOR_TRANSFER_HLG)
                }
            }
            _state.update {
                it.copy(
                    audioTracks = audios,
                    subtitleTracks = subs,
                    selectedAudioTrack = audios.firstOrNull { t -> t.isSelected },
                    selectedSubtitleTrack = subs.firstOrNull { t -> t.isSelected },
                    videoQualities = heights,
                    isHdr = hdrActive,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (hasPendingRevert) {
                pendingRevertJob?.cancel()
                hasPendingRevert = false
                val prevAudio = pendingPrevAudio
                val prevQuality = pendingPrevQuality
                pendingPrevAudio = null
                pendingPrevQuality = null

                val fallbackAudio = prevAudio?.takeIf { it.isSupported }
                    ?: _state.value.audioTracks.firstOrNull { it.isSupported }
                if (prevAudio != null || fallbackAudio != null) {
                    fallbackAudio?.let { TrackSelectionHelper.selectAudioTrack(exoPlayer, it) }
                }
                if (prevQuality != null) {
                    TrackSelectionHelper.selectVideoQuality(exoPlayer, prevQuality)
                    _state.update { it.copy(selectedQuality = prevQuality) }
                } else {
                    TrackSelectionHelper.selectVideoQuality(exoPlayer, VideoQualityOption.Auto)
                    _state.update { it.copy(selectedQuality = VideoQualityOption.Auto) }
                }

                val resumePos = _state.value.positionMs
                exoPlayer.prepare()
                if (resumePos > 0L) exoPlayer.seekTo(resumePos)
                exoPlayer.play()

                Toast.makeText(
                    context,
                    "Selected audio/quality is not supported. Reverted.",
                    Toast.LENGTH_SHORT,
                ).show()
                onTracksChanged?.invoke(
                    fallbackAudio ?: _state.value.selectedAudioTrack,
                    _state.value.selectedSubtitleTrack,
                    _state.value.selectedQuality,
                )
                return
            }

            val errName = error.errorCodeName
            val fullMsg = "${errName}: ${error.message.orEmpty()} ${error.cause?.message.orEmpty()}".lowercase()
            val isDecoderUnsupported = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            ) || fullMsg.contains("no_exceeds_capabilities") ||
                fullMsg.contains("no_unsupported_type") ||
                fullMsg.contains("format_supported=no")

            _state.update {
                it.copy(
                    playbackState = PurePlaybackState.ERROR,
                    isBuffering = false,
                    error = error.localizedMessage ?: "Playback failed",
                    isFatalUnsupported = isDecoderUnsupported,
                )
            }
        }
    }

    init {
        exoPlayer.addListener(playerListener)
    }

    private fun applyPreferredTracks(
        audios: List<PureTrackInfo>,
        subs: List<PureTrackInfo>,
        heights: List<Int>,
    ) {
        val prefs = pendingPreferredTracks ?: return
        val supportedAudios = audios.filter { it.isSupported }.ifEmpty { audios }

        if (!prefs.audioLanguage.isNullOrBlank()) {
            val matched = TrackSelectionHelper.findBestMatchingTrack(
                supportedAudios,
                prefs.audioLanguage,
                prefs.audioDuplicateIndex,
            ) ?: supportedAudios.firstOrNull()
            matched?.let {
                val prev = lastGoodAudio ?: audios.firstOrNull { a -> a.isSelected }
                armTrackRevert(prevAudio = prev) { lastGoodAudio = it }
                TrackSelectionHelper.selectAudioTrack(exoPlayer, it)
            }
        }

        val prefSub = prefs.subtitleLanguage
        if (prefSub != null) {
            if (prefSub.equals("off", ignoreCase = true) || prefSub.equals("none", ignoreCase = true) || prefSub.isBlank()) {
                TrackSelectionHelper.selectSubtitleTrack(exoPlayer, null)
            } else {
                TrackSelectionHelper.findBestMatchingTrack(subs, prefSub, prefs.subtitleDuplicateIndex)
                    ?.let { TrackSelectionHelper.selectSubtitleTrack(exoPlayer, it) }
            }
        }

        val targetHeight = prefs.resolvedQualityHeight()
        if (targetHeight != null && heights.isNotEmpty()) {
            val resolvedHeight = if (heights.contains(targetHeight)) {
                targetHeight
            } else {
                // Fall back to closest available supported resolution
                heights.minByOrNull { kotlin.math.abs(it - targetHeight) }
            }
            if (resolvedHeight != null) {
                val option = VideoQualityOption.Height(resolvedHeight)
                armTrackRevert(prevQuality = lastGoodQuality) { lastGoodQuality = option }
                TrackSelectionHelper.selectVideoQuality(exoPlayer, option)
                _state.update { it.copy(selectedQuality = option) }
            }
        }
    }

    fun load(
        uri: String,
        headers: Map<String, String> = emptyMap(),
        initialPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        preferredTracks: PreferredTracks? = null,
        autoFixSeekIndex: Boolean = false,
        mediaTitle: String? = null,
        mediaSubtitle: String? = null,
        artworkUrl: String? = null,
    ) {
        currentUri = uri
        currentHeaders = headers
        pendingInitialPositionMs = initialPositionMs
        initialSeekApplied = false
        preferredTracksApplied = false
        pendingPreferredTracks = preferredTracks
        lastCheckpointMs = System.currentTimeMillis()

        val sysVol = getSystemVolumeFraction()
        _state.update {
            PurePlayerState(
                playbackState = PurePlaybackState.LOADING,
                isBuffering = true,
                volume = sysVol,
                muted = sysVol == 0f,
                playbackRate = exoPlayer.playbackParameters.speed,
            )
        }

        if (autoFixSeekIndex && (uri.startsWith("file://") || uri.startsWith("/"))) {
            scope.launch {
                val repair = PurePlayerMkvFixer.repairAsync(context, uri, replaceInPlace = true)
                val finalUri = if (repair.success) repair.fixedUri else uri
                prepareAndPlay(finalUri, headers, autoPlay, mediaTitle, mediaSubtitle, artworkUrl)
            }
        } else {
            prepareAndPlay(uri, headers, autoPlay, mediaTitle, mediaSubtitle, artworkUrl)
        }
    }

    private fun prepareAndPlay(
        uri: String,
        headers: Map<String, String>,
        autoPlay: Boolean,
        mediaTitle: String? = null,
        mediaSubtitle: String? = null,
        artworkUrl: String? = null,
    ) {
        httpDataSourceFactory.setDefaultRequestProperties(headers)
        val parsed = VideoUrlParser.fromUri(uri, headers)
        val metadata = MediaMetadata.Builder()
            .apply {
                if (!mediaTitle.isNullOrBlank()) setTitle(mediaTitle)
                if (!mediaSubtitle.isNullOrBlank()) setSubtitle(mediaSubtitle)
                if (!artworkUrl.isNullOrBlank()) setArtworkUri(Uri.parse(artworkUrl))
            }
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(parsed.uri))
            .setMediaMetadata(metadata)
            .apply { if (parsed.mimeType != null) setMimeType(parsed.mimeType) }
            .build()

        val startPos = pendingInitialPositionMs.coerceAtLeast(0L)
        if (startPos > 0L) {
            exoPlayer.setMediaItem(mediaItem, startPos)
        } else {
            exoPlayer.setMediaItem(mediaItem)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
        startProgressLoop()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        val interval = if (isTv) 500L else 250L
        progressJob = scope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val buf = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 }

                _state.update {
                    it.copy(
                        positionMs = pos,
                        bufferedPositionMs = buf,
                        durationMs = dur ?: it.durationMs,
                    )
                }

                val now = System.currentTimeMillis()
                if (exoPlayer.isPlaying && now - lastCheckpointMs >= CHECKPOINT_INTERVAL_MS) {
                    lastCheckpointMs = now
                    onCheckpoint?.invoke(getSnapshot())
                }
                delay(interval)
            }
        }
    }

    fun play() {
        exoPlayer.playWhenReady = true
        exoPlayer.play()
    }

    fun pause() {
        exoPlayer.pause()
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) pause() else play()
    }

    fun replay() {
        exoPlayer.seekTo(0L)
        exoPlayer.play()
    }

    fun seekToMs(positionMs: Long) {
        val dur = _state.value.durationMs
        val clamped = if (dur != null && dur > 0) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekByMs(deltaMs: Long) {
        seekToMs(exoPlayer.currentPosition + deltaMs)
    }

    fun setVolume(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        if (!isTv && audioManager != null) {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = kotlin.math.round(clamped * max).toInt().coerceIn(0, max)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            exoPlayer.volume = 1f
        } else {
            exoPlayer.volume = clamped
        }
        _state.update { it.copy(volume = clamped, muted = clamped == 0f) }
    }

    fun setMuted(muted: Boolean) {
        if (!isTv && audioManager != null) {
            if (muted) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            } else {
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val restore = _state.value.volume.takeIf { it > 0f } ?: 0.5f
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, kotlin.math.round(restore * max).toInt().coerceIn(1, max), 0)
            }
            exoPlayer.volume = 1f
        } else {
            exoPlayer.volume = if (muted) 0f else _state.value.volume.takeIf { it > 0f } ?: 1f
        }
        _state.update { it.copy(muted = muted) }
    }

    fun setPlaybackRate(rate: Float) {
        val clamped = rate.coerceIn(0.25f, 4.0f)
        exoPlayer.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackRate = clamped) }
    }

    fun selectAudio(track: PureTrackInfo) {
        if (!track.isSupported) {
            val fallback = _state.value.audioTracks.firstOrNull { it.isSupported }
            if (fallback != null && fallback.id != track.id) {
                TrackSelectionHelper.selectAudioTrack(exoPlayer, fallback)
                Toast.makeText(context, "Selected audio is not supported. Switched to ${fallback.label}.", Toast.LENGTH_SHORT).show()
                onTracksChanged?.invoke(fallback, _state.value.selectedSubtitleTrack, _state.value.selectedQuality)
                return
            }
        }
        val prev = lastGoodAudio ?: _state.value.selectedAudioTrack
        armTrackRevert(prevAudio = prev) { lastGoodAudio = track }
        TrackSelectionHelper.selectAudioTrack(exoPlayer, track)
        onTracksChanged?.invoke(track, _state.value.selectedSubtitleTrack, _state.value.selectedQuality)
    }

    fun selectSubtitle(track: PureTrackInfo?) {
        TrackSelectionHelper.selectSubtitleTrack(exoPlayer, track)
        onTracksChanged?.invoke(_state.value.selectedAudioTrack, track, _state.value.selectedQuality)
    }

    fun selectVideoQuality(quality: VideoQualityOption) {
        val prev = lastGoodQuality
        armTrackRevert(prevQuality = prev) { lastGoodQuality = quality }
        TrackSelectionHelper.selectVideoQuality(exoPlayer, quality)
        _state.update { it.copy(selectedQuality = quality) }
        onTracksChanged?.invoke(_state.value.selectedAudioTrack, _state.value.selectedSubtitleTrack, quality)
    }

    fun skipIntro(introEndSec: Double) {
        seekToMs((introEndSec * 1000).toLong())
    }

    fun skipCredits() {
        if (onNextEpisode != null || !nextEpisodeUrl.isNullOrBlank()) {
            nextEpisode()
        } else {
            val dur = _state.value.durationMs ?: return
            seekToMs(dur)
        }
    }

    fun nextEpisode() {
        if (onNextEpisode != null) {
            onNextEpisode.invoke(this)
        } else if (!nextEpisodeUrl.isNullOrBlank()) {
            load(nextEpisodeUrl!!, headers = currentHeaders)
        }
    }

    fun previousEpisode() {
        if (onPreviousEpisode != null) {
            onPreviousEpisode.invoke(this)
        } else if (!previousEpisodeUrl.isNullOrBlank()) {
            load(previousEpisodeUrl!!, headers = currentHeaders)
        }
    }

    fun getSnapshot(): PlaybackSnapshot {
        val dur = _state.value.durationMs
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        return PlaybackSnapshot(
            positionMs = if (_state.value.ended && dur != null) dur else pos,
            durationMs = dur,
            ended = _state.value.ended,
        )
    }

    fun saveProgress(reason: String) {
        onSaveProgress?.invoke(reason, getSnapshot())
    }

    fun release() {
        saveProgress("exit")
        progressJob?.cancel()
        exoPlayer.removeListener(playerListener)
        runCatching { mediaSession?.release() }
        exoPlayer.release()
        scope.cancel()
    }
}
