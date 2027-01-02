package com.pureplayer.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata as CastMediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.pureplayer.utils.VideoUrlParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CastTrackInfo(
    val id: Long,
    val label: String,
    val language: String?,
    val isSelected: Boolean,
)

/**
 * PurePlayerCastManager - Direct CastContext + RemoteMediaClient integration.
 * Serves local `file://` / `content://` and direct remote video files via [PurePlayerLocalCastServer].
 */
@OptIn(UnstableApi::class)
class PurePlayerCastManager(
    private val context: Context,
    private val transcoder: CastTranscoder? = null,
) {

    private val localServer = PurePlayerLocalCastServer(context, transcoder)
    private var castContext: CastContext? = null

    init {
        transcoder?.setOnErrorListener { msg ->
            onCastError?.invoke(msg)
        }
    }

    private val _isCasting = MutableStateFlow(false)
    val isCasting: StateFlow<Boolean> = _isCasting.asStateFlow()

    private val _castAvailable = MutableStateFlow(false)
    val castAvailable: StateFlow<Boolean> = _castAvailable.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _castIsPlaying = MutableStateFlow(true)
    val castIsPlaying: StateFlow<Boolean> = _castIsPlaying.asStateFlow()

    private val _castAudioTracks = MutableStateFlow<List<CastTrackInfo>>(emptyList())
    val castAudioTracks: StateFlow<List<CastTrackInfo>> = _castAudioTracks.asStateFlow()

    private val _castSubtitleTracks = MutableStateFlow<List<CastTrackInfo>>(emptyList())
    val castSubtitleTracks: StateFlow<List<CastTrackInfo>> = _castSubtitleTracks.asStateFlow()

    private val _castEnded = MutableStateFlow(false)
    val castEnded: StateFlow<Boolean> = _castEnded.asStateFlow()

    private var activeVideoTrackId: Long? = null
    private var activeAudioTrackId: Long? = null
    private var activeSubtitleTrackId: Long? = null
    private var observedClient: RemoteMediaClient? = null
    private var lastProgressEmitAtMs: Long = 0L
    private var lastKnownPosMs: Long = 0L
    private var lastKnownDurMs: Long = 0L
    private val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    var onProgressUpdate: ((positionMs: Long, durationMs: Long) -> Unit)? = null
    var onCastError: ((message: String) -> Unit)? = null

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = progressScope.launch {
            while (isActive && _isCasting.value) {
                delay(10_000)
                flushProgress()
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
        progressJob = null
    }

    private val remoteCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = refreshTracksFromRemote()
        override fun onMetadataUpdated() = refreshTracksFromRemote()
    }

    private fun attachRemoteCallback(session: CastSession?) {
        val client = session?.remoteMediaClient
        if (observedClient !== client) {
            observedClient?.unregisterCallback(remoteCallback)
            observedClient = client
            client?.registerCallback(remoteCallback)
        }
        refreshTracksFromRemote()
    }

    private fun refreshTracksFromRemote() {
        val client = observedClient ?: castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        _castIsPlaying.value = client.isPlaying
        val pos = client.approximateStreamPosition.coerceAtLeast(0L)
        val dur = client.streamDuration.coerceAtLeast(0L)
        if (pos > 0L) lastKnownPosMs = pos
        if (dur > 0L) lastKnownDurMs = dur
        val now = System.currentTimeMillis()
        if (pos > 0L && now - lastProgressEmitAtMs >= 8_000L) {
            lastProgressEmitAtMs = now
            onProgressUpdate?.invoke(pos, dur)
        }
        val status = client.mediaStatus ?: return
        if (status.playerState == MediaStatus.PLAYER_STATE_IDLE &&
            status.idleReason == MediaStatus.IDLE_REASON_FINISHED
        ) {
            _castEnded.value = true
        } else if (status.playerState == MediaStatus.PLAYER_STATE_IDLE &&
            status.idleReason == MediaStatus.IDLE_REASON_ERROR
        ) {
            onCastError?.invoke("TV failed to play this video format or stream.")
        }
        val tracks = status.mediaInfo?.mediaTracks.orEmpty()
        val activeIds = status.activeTrackIds?.toSet().orEmpty()

        activeVideoTrackId = tracks.firstOrNull { it.type == MediaTrack.TYPE_VIDEO && it.id in activeIds }?.id
            ?: tracks.firstOrNull { it.type == MediaTrack.TYPE_VIDEO }?.id

        val audioList = tracks.filter { it.type == MediaTrack.TYPE_AUDIO }.mapIndexed { idx, t ->
            val sel = t.id in activeIds
            if (sel) activeAudioTrackId = t.id
            val lang = t.language?.takeIf { it.isNotBlank() }
            val name = t.name?.takeIf { it.isNotBlank() } ?: lang?.uppercase() ?: "Audio ${idx + 1}"
            CastTrackInfo(id = t.id, label = name, language = lang, isSelected = sel)
        }
        val subList = tracks.filter { it.type == MediaTrack.TYPE_TEXT }.mapIndexed { idx, t ->
            val sel = t.id in activeIds
            if (sel) activeSubtitleTrackId = t.id
            val lang = t.language?.takeIf { it.isNotBlank() }
            val name = t.name?.takeIf { it.isNotBlank() } ?: lang?.uppercase() ?: "Subtitle ${idx + 1}"
            CastTrackInfo(id = t.id, label = name, language = lang, isSelected = sel)
        }
        if (subList.none { it.isSelected }) activeSubtitleTrackId = null
        _castAudioTracks.value = audioList
        _castSubtitleTracks.value = subList
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            _isCasting.value = true
            _connectedDeviceName.value = session.castDevice?.friendlyName
            attachRemoteCallback(session)
            startProgressLoop()
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _isCasting.value = false
            _connectedDeviceName.value = null
            attachRemoteCallback(null)
            stopProgressLoop()
            localServer.stop()
        }
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionEnded(session: CastSession, error: Int) {
            flushProgress()
            stopProgressLoop()
            _isCasting.value = false
            _connectedDeviceName.value = null
            _castAudioTracks.value = emptyList()
            _castSubtitleTracks.value = emptyList()
            attachRemoteCallback(null)
            localServer.stop()
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            _isCasting.value = true
            _connectedDeviceName.value = session.castDevice?.friendlyName
            attachRemoteCallback(session)
            startProgressLoop()
        }
        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _isCasting.value = false
            _connectedDeviceName.value = null
            localServer.stop()
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    fun init() {
        try {
            val ctx = CastContext.getSharedInstance(context)
            castContext = ctx
            ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
            _castAvailable.value = true
            val session = ctx.sessionManager.currentCastSession
            _isCasting.value = session?.isConnected == true
            _connectedDeviceName.value = session?.castDevice?.friendlyName
            attachRemoteCallback(session)
            if (session?.isConnected == true) startProgressLoop()
        } catch (_: Exception) {
            _castAvailable.value = false
            _isCasting.value = false
            _connectedDeviceName.value = null
        }
    }

    fun getProgressSnapshot(): Pair<Long, Long> {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            val pos = remoteClient.approximateStreamPosition.coerceAtLeast(0L)
            val dur = remoteClient.streamDuration.coerceAtLeast(0L)
            if (pos > 0L) lastKnownPosMs = pos
            if (dur > 0L) lastKnownDurMs = dur
        }
        return lastKnownPosMs to lastKnownDurMs
    }

    fun flushProgress() {
        val (pos, dur) = getProgressSnapshot()
        if (pos > 0L) {
            lastProgressEmitAtMs = System.currentTimeMillis()
            onProgressUpdate?.invoke(pos, dur)
        }
    }

    fun clearCastEnded() {
        _castEnded.value = false
    }

    fun togglePlayPause() {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        if (remoteClient.isPlaying) {
            remoteClient.pause()
            _castIsPlaying.value = false
        } else {
            remoteClient.play()
            _castIsPlaying.value = true
        }
    }

    fun seekBy(deltaMs: Long) {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        val target = (remoteClient.approximateStreamPosition + deltaMs).coerceAtLeast(0L)
        remoteClient.seek(com.google.android.gms.cast.MediaSeekOptions.Builder().setPosition(target).build())
    }

    fun stopCasting() {
        flushProgress()
        stopProgressLoop()
        runCatching {
            castContext?.sessionManager?.endCurrentSession(true)
        }
        _isCasting.value = false
        _connectedDeviceName.value = null
        localServer.stop()
    }

    fun setActiveVideoTrackId(id: Long?) {
        activeVideoTrackId = id
    }

    fun setActiveAudioTrackId(id: Long?) {
        activeAudioTrackId = id
    }

    fun selectCastAudioTrack(trackId: Long) {
        activeAudioTrackId = trackId
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        val ids = listOfNotNull(activeVideoTrackId, activeAudioTrackId, activeSubtitleTrackId).toLongArray()
        remoteClient.setActiveMediaTracks(ids)
        _castAudioTracks.value = _castAudioTracks.value.map { it.copy(isSelected = it.id == trackId) }
    }

    fun selectCastSubtitleTrack(trackId: Long?) {
        activeSubtitleTrackId = trackId
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        val ids = listOfNotNull(activeVideoTrackId, activeAudioTrackId, activeSubtitleTrackId).toLongArray()
        remoteClient.setActiveMediaTracks(ids)
        _castSubtitleTracks.value = _castSubtitleTracks.value.map { it.copy(isSelected = it.id == trackId) }
    }

    fun syncSubtitleTrack(subtitleTrackId: Long?) {
        selectCastSubtitleTrack(subtitleTrackId)
    }

    fun castMedia(
        uriString: String,
        title: String? = null,
        subtitle: String? = null,
        mimeType: String? = null,
        startPositionMs: Long = 0L,
        headers: Map<String, String> = emptyMap(),
    ) {
        _castEnded.value = false
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        runCatching {
            val parsed = Uri.parse(uriString)
            val resolvedMime = mimeType ?: VideoUrlParser.fromUri(uriString, headers).mimeType ?: run {
                val path = uriString.substringBefore('?').substringBefore('#').lowercase()
                when {
                    path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                    path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                    path.endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
                    path.endsWith(".webm") -> MimeTypes.VIDEO_WEBM
                    else -> MimeTypes.VIDEO_MP4
                }
            }
            val isAdaptive = resolvedMime == MimeTypes.APPLICATION_M3U8 || resolvedMime == MimeTypes.APPLICATION_MPD
            if (resolvedMime == MimeTypes.APPLICATION_MPD) {
                onCastError?.invoke("DASH (.mpd) streams are not supported for casting yet.")
                return
            }
            val isNonMp4Direct = !isAdaptive && resolvedMime != MimeTypes.VIDEO_MP4
            val willTranscode = transcoder?.needsTranscode(uriString, resolvedMime) == true
            if (isNonMp4Direct && !willTranscode) {
                onCastError?.invoke("This video format (${resolvedMime.substringAfter('/')}) is not supported for casting on this device.")
                return
            }
            val castUri = localServer.start(parsed, headers, startPositionMs) ?: uriString

            Log.d("PurePlayerCastManager", "castMedia uri=$castUri mime=$resolvedMime transcode=$willTranscode pos=$startPositionMs")

            val castMeta = CastMediaMetadata(CastMediaMetadata.MEDIA_TYPE_MOVIE).apply {
                if (!title.isNullOrBlank()) putString(CastMediaMetadata.KEY_TITLE, title)
                if (!subtitle.isNullOrBlank()) putString(CastMediaMetadata.KEY_SUBTITLE, subtitle)
            }
            val castContentType = when {
                willTranscode -> "video/mp4"
                resolvedMime == MimeTypes.APPLICATION_M3U8 -> "application/vnd.apple.mpegurl"
                else -> resolvedMime
            }
            val loadStartPos = if (willTranscode) 0L else startPositionMs.coerceAtLeast(0L)
            val mediaInfo = MediaInfo.Builder(castUri)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(castContentType)
                .setMetadata(castMeta)
                .build()
            val loadReq = MediaLoadRequestData.Builder()
                .setMediaInfo(mediaInfo)
                .setAutoplay(true)
                .setCurrentTime(loadStartPos)
                .build()
            remoteClient.load(loadReq).setResultCallback { result ->
                if (!result.status.isSuccess) {
                    val errMsg = "TV could not play this stream (${result.status.statusMessage ?: "code ${result.status.statusCode}"})."
                    Log.w("PurePlayerCastManager", "remoteMediaClient.load failed: $errMsg")
                    onCastError?.invoke(errMsg)
                } else {
                    _castIsPlaying.value = true
                    Log.d("PurePlayerCastManager", "remoteMediaClient.load succeeded")
                }
            }
        }.onFailure {
            Log.w("PurePlayerCastManager", "castMedia failed: ${it.message}")
            onCastError?.invoke("Casting failed: ${it.message ?: "unsupported format"}")
        }
    }

    fun release() {
        stopProgressLoop()
        runCatching {
            observedClient?.unregisterCallback(remoteCallback)
            castContext?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
        }
        observedClient = null
        castContext = null
        localServer.stop()
    }
}
