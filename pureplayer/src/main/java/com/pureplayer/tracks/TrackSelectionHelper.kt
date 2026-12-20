package com.pureplayer.tracks

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import java.util.Locale

data class PureTrackInfo(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val trackGroup: TrackGroup,
    val format: Format,
    val label: String,
    val language: String?,
    val duplicateIndex: Int,
    val isSelected: Boolean,
    val isSupported: Boolean = true,
)

sealed interface VideoQualityOption {
    data object Auto : VideoQualityOption
    data class Height(val height: Int) : VideoQualityOption
}

data class PreferredTracks(
    val audioLanguage: String? = null,
    val audioDuplicateIndex: Int? = null,
    val subtitleLanguage: String? = null,
    val subtitleDuplicateIndex: Int? = null,
    val qualityHeight: Int? = null,
    val quality: String? = null,
) {
    fun resolvedQualityHeight(): Int? {
        if (qualityHeight != null && qualityHeight > 0) return qualityHeight
        val q = quality?.trim()?.lowercase() ?: return null
        if (q == "auto" || q.isEmpty()) return null
        return q.replace(Regex("[^0-9]"), "").toIntOrNull()?.takeIf { it > 0 }
    }
}

/**
 * Inspects Media3 `Tracks` (`C.TRACK_TYPE_AUDIO`, `C.TRACK_TYPE_TEXT`, `C.TRACK_TYPE_VIDEO`)
 * and applies `TrackSelectionOverride` / `maxVideoSize`.
 */
@OptIn(UnstableApi::class)
object TrackSelectionHelper {

    fun getAudioTracks(tracks: Tracks): List<PureTrackInfo> =
        extractTracks(tracks, C.TRACK_TYPE_AUDIO, "Audio")

    fun getSubtitleTracks(tracks: Tracks): List<PureTrackInfo> =
        extractTracks(tracks, C.TRACK_TYPE_TEXT, "Subtitle")

    fun getVideoHeights(tracks: Tracks): List<Int> {
        val heights = linkedSetOf<Int>()
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (i in 0 until group.length) {
                    val h = group.getTrackFormat(i).height
                    if (h > 0 && group.isTrackSupported(i)) {
                        heights.add(h)
                    }
                }
            }
        }
        return heights.sortedDescending()
    }

    private fun extractTracks(
        tracks: Tracks,
        trackType: @C.TrackType Int,
        fallbackPrefix: String,
    ): List<PureTrackInfo> {
        val result = mutableListOf<PureTrackInfo>()
        val langCounts = mutableMapOf<String, Int>()
        var gIdx = 0

        for (group in tracks.groups) {
            if (group.type != trackType) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val langKey = normalizeLanguageName(fmt.language) ?: fmt.language ?: "und"
                val dupIdx = langCounts[langKey] ?: 0
                langCounts[langKey] = dupIdx + 1

                val displayLang = normalizeLanguageName(fmt.language)
                val rawLabel = fmt.label?.takeIf { it.isNotBlank() }
                val baseLabel = when {
                    rawLabel != null && displayLang != null && !rawLabel.contains(displayLang, ignoreCase = true) ->
                        "$displayLang ($rawLabel)"
                    rawLabel != null -> rawLabel
                    displayLang != null -> displayLang
                    else -> "$fallbackPrefix ${result.size + 1}"
                }
                val codecSuffix = fmt.codecs?.let { " • $it" }.orEmpty()
                val label = if (dupIdx > 0 && rawLabel == null) "$baseLabel #${dupIdx + 1}$codecSuffix" else "$baseLabel$codecSuffix"

                result.add(
                    PureTrackInfo(
                        id = "${group.mediaTrackGroup.id}_$i",
                        groupIndex = gIdx,
                        trackIndex = i,
                        trackGroup = group.mediaTrackGroup,
                        format = fmt,
                        label = label,
                        language = fmt.language,
                        duplicateIndex = dupIdx,
                        isSelected = group.isTrackSelected(i),
                        isSupported = group.isTrackSupported(i),
                    )
                )
            }
            gIdx++
        }
        return result
    }

    fun selectAudioTrack(player: Player, track: PureTrackInfo) {
        val params = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(track.trackGroup, listOf(track.trackIndex)))
            .build()
        player.trackSelectionParameters = params
    }

    fun selectSubtitleTrack(player: Player, track: PureTrackInfo?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (track == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(track.trackGroup, listOf(track.trackIndex)))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun selectVideoQuality(player: Player, quality: VideoQualityOption) {
        val builder = player.trackSelectionParameters.buildUpon()
        when (quality) {
            is VideoQualityOption.Auto -> {
                builder.clearVideoSizeConstraints()
            }
            is VideoQualityOption.Height -> {
                builder.setMaxVideoSize(Int.MAX_VALUE, quality.height)
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    fun findBestMatchingTrack(
        tracks: List<PureTrackInfo>,
        targetLanguage: String?,
        duplicateIndex: Int? = null,
    ): PureTrackInfo? {
        if (targetLanguage.isNullOrBlank() || tracks.isEmpty()) return null
        val matches = tracks.filter { matchesLanguage(it, targetLanguage) }
        if (matches.isEmpty()) return null
        if (duplicateIndex != null) {
            matches.firstOrNull { it.duplicateIndex == duplicateIndex }?.let { return it }
        }
        return matches.first()
    }

    fun matchesLanguage(track: PureTrackInfo, targetLang: String): Boolean {
        val target = targetLang.trim().lowercase(Locale.ROOT)
        if (target.isEmpty() || target == "und" || target == "unknown") return false

        val trackLang = track.language?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val trackLabel = track.label.trim().lowercase(Locale.ROOT)

        val resolvedTarget = normalizeLanguageName(targetLang)?.lowercase(Locale.ROOT)
        val resolvedTrack = normalizeLanguageName(track.language)?.lowercase(Locale.ROOT)
        if (resolvedTarget != null && resolvedTrack != null && resolvedTarget == resolvedTrack) return true

        if (trackLabel == target || trackLabel.contains(target)) return true
        if (trackLang.isNotEmpty() && trackLang != "und" && trackLang != "unknown") {
            if (trackLang == target ||
                (target.length >= 2 && trackLang.startsWith(target)) ||
                (trackLang.length >= 2 && target.startsWith(trackLang))
            ) {
                return true
            }
        }
        return false
    }

    fun normalizeLanguageName(code: String?): String? {
        val c = code?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (c.isEmpty() || c == "und" || c == "unknown") return null
        return when (c) {
            "en", "eng", "english" -> "English"
            "hi", "hin", "hindi" -> "Hindi"
            "ml", "mal", "malayalam" -> "Malayalam"
            "ta", "tam", "tamil" -> "Tamil"
            "te", "tel", "telugu" -> "Telugu"
            "kn", "kan", "kannada" -> "Kannada"
            "ja", "jpn", "japanese" -> "Japanese"
            "ko", "kor", "korean" -> "Korean"
            "es", "spa", "spanish" -> "Spanish"
            "fr", "fra", "fre", "french" -> "French"
            "de", "deu", "ger", "german" -> "German"
            "it", "ita", "italian" -> "Italian"
            "pt", "por", "portuguese" -> "Portuguese"
            "ru", "rus", "russian" -> "Russian"
            "zh", "zho", "chi", "chinese" -> "Chinese"
            "ar", "ara", "arabic" -> "Arabic"
            else -> Locale(c).displayLanguage.takeIf { it.isNotBlank() && !it.equals(c, ignoreCase = true) }
                ?: c.replaceFirstChar { it.uppercaseChar() }
        }
    }
}
