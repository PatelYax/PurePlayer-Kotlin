package com.pureplayer.cast

import java.io.InputStream

/**
 * Optional transcoder hook used by [PurePlayerLocalCastServer] on mobile builds to remux
 * non-Chromecast-native containers/audio (e.g., MKV, WebM, AVI, AC3/E-AC3/DTS) into
 * fragmented MP4 + AAC on the fly.
 */
interface CastTranscoder {
    fun needsTranscode(urlOrPath: String, mimeType: String?): Boolean
    fun startStream(inputUri: String, headers: Map<String, String>, startMs: Long): InputStream?
    fun stop()
    fun setOnErrorListener(listener: ((String) -> Unit)?) {}
}
