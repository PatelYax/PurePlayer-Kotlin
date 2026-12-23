package com.pureplayer.utils

import android.net.Uri
import androidx.media3.common.MimeTypes
import java.net.URL

data class ParsedVideoSource(
    val uri: String,
    val format: VideoFormat,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

enum class VideoFormat {
    AUTO,
    HLS,
    DASH,
}

/**
 * Port of `parseVideoUrl.ts` — validates HTTP/HTTPS URLs and detects HLS/DASH MIME types.
 */
object VideoUrlParser {

    fun parseVideoUrl(input: String, headers: Map<String, String> = emptyMap()): ParsedVideoSource {
        val trimmed = input.trim()
        val uri = trimmed.replace(Regex("^https?(?=://)", RegexOption.IGNORE_CASE)) {
            it.value.lowercase()
        }

        val authorityRegex = Regex("^https?://([^/?#\\\\\\s]+)")
        val authority = authorityRegex.find(uri)?.groupValues?.getOrNull(1)
        if (authority.isNullOrEmpty() || uri.any { it.isWhitespace() || it == '\\' }) {
            throw IllegalArgumentException("Enter a valid HTTP or HTTPS video URL.")
        }
        if (authority.contains('@')) {
            throw IllegalArgumentException("Remove the username and password from the video URL.")
        }

        val parsed = try {
            URL(uri)
        } catch (_: Exception) {
            throw IllegalArgumentException("Enter a valid HTTP or HTTPS video URL.")
        }
        if (parsed.host.isNullOrBlank()) {
            throw IllegalArgumentException("Enter a valid HTTP or HTTPS video URL.")
        }

        val path = (parsed.path ?: "").lowercase()
        val (format, mimeType) = when {
            path.endsWith(".m3u8") || path.contains("/range/") -> VideoFormat.HLS to MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> VideoFormat.DASH to MimeTypes.APPLICATION_MPD
            else -> VideoFormat.AUTO to null
        }

        return ParsedVideoSource(
            uri = uri,
            format = format,
            mimeType = mimeType,
            headers = headers,
        )
    }

    fun fromUri(uri: String, headers: Map<String, String> = emptyMap()): ParsedVideoSource {
        val lower = uri.trim().lowercase()
        return if (lower.startsWith("http://") || lower.startsWith("https://")) {
            parseVideoUrl(uri, headers)
        } else {
            val path = Uri.parse(uri).path?.lowercase().orEmpty()
            val (format, mimeType) = when {
                path.endsWith(".m3u8") -> VideoFormat.HLS to MimeTypes.APPLICATION_M3U8
                path.endsWith(".mpd") -> VideoFormat.DASH to MimeTypes.APPLICATION_MPD
                else -> VideoFormat.AUTO to null
            }
            ParsedVideoSource(uri = uri, format = format, mimeType = mimeType, headers = headers)
        }
    }
}
