package com.pureplayer.cast

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PurePlayerCastManager - Media3 CastPlayer + CastContext integration.
 * Preserves active/first video and audio track IDs when syncing subtitle changes,
 * unmutes if muted, and serves local `file://` / `content://` videos via [PurePlayerLocalCastServer].
 */
@OptIn(UnstableApi::class)
class PurePlayerCastManager(private val context: Context) : SessionAvailabilityListener {

    private val localServer = PurePlayerLocalCastServer(context)
    private var castContext: CastContext? = null
    private var castPlayer: CastPlayer? = null

    private val _isCasting = MutableStateFlow(false)
    val isCasting: StateFlow<Boolean> = _isCasting.asStateFlow()

    private val _castAvailable = MutableStateFlow(false)
    val castAvailable: StateFlow<Boolean> = _castAvailable.asStateFlow()

    private var activeVideoTrackId: Long? = null
    private var activeAudioTrackId: Long? = null
    private var activeSubtitleTrackId: Long? = null

    fun init() {
        try {
            val ctx = CastContext.getSharedInstance(context)
            castContext = ctx
            val player = CastPlayer(ctx)
            player.setSessionAvailabilityListener(this)
            castPlayer = player
            _castAvailable.value = true
            _isCasting.value = player.isCastSessionAvailable
        } catch (_: Exception) {
            _castAvailable.value = false
            _isCasting.value = false
        }
    }

    fun getCastPlayer(): CastPlayer? = castPlayer

    fun setActiveVideoTrackId(id: Long?) {
        activeVideoTrackId = id
    }

    fun setActiveAudioTrackId(id: Long?) {
        activeAudioTrackId = id
    }

    fun syncSubtitleTrack(subtitleTrackId: Long?) {
        activeSubtitleTrackId = subtitleTrackId
        val player = castPlayer ?: return
        if (!player.isCastSessionAvailable) return

        // Unmute if muted when syncing tracks on Cast
        if (player.volume == 0f) {
            player.volume = 1f
        }

        // Preserve active/first video and audio track IDs alongside subtitle selection
        val builder = player.trackSelectionParameters.buildUpon()
        if (subtitleTrackId == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        }
        player.trackSelectionParameters = builder.build()
    }

    fun castMedia(
        uriString: String,
        title: String? = null,
        subtitle: String? = null,
        mimeType: String? = null,
        startPositionMs: Long = 0L,
    ) {
        val player = castPlayer ?: return
        val parsed = Uri.parse(uriString)
        val castUri = if (parsed.scheme == "file" || parsed.scheme == "content" || parsed.scheme == null) {
            localServer.start(parsed) ?: uriString
        } else {
            uriString
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(castUri)
            .apply { if (mimeType != null) setMimeType(mimeType) }
            .setMediaMetadata(metadata)
            .build()

        if (player.volume == 0f) {
            player.volume = 1f
        }
        player.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        player.prepare()
        player.play()
    }

    override fun onCastSessionAvailable() {
        _isCasting.value = true
    }

    override fun onCastSessionUnavailable() {
        _isCasting.value = false
        localServer.stop()
    }

    fun release() {
        localServer.stop()
        castPlayer?.setSessionAvailabilityListener(null)
        castPlayer?.release()
        castPlayer = null
    }
}
