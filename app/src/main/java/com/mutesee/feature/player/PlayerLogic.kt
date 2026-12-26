package com.mutesee.feature.player

import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.LyricLine
import com.mutesee.core.source.Lyrics
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.SourceException

/** User-facing reasons a song could not be played. */
enum class PlaybackErrorReason { Timeout, Network, Decrypt, Unavailable, Unknown }

/** Loading state of the lyrics of the current song. */
sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Ready(val lyrics: Lyrics) : LyricsState
    data object Missing : LyricsState
}

/** Maps a source error to a plain-language reason shown in the player. */
fun playbackErrorReason(error: Throwable): PlaybackErrorReason {
    val code = (error as? SourceException)?.code
    return when {
        code == "TIMEOUT" -> PlaybackErrorReason.Timeout
        code == "NETWORK" -> PlaybackErrorReason.Network
        code == "INVALID_LEVEL" || code == "INVALID_SOURCE" || code == "INVALID_RID" ->
            PlaybackErrorReason.Unavailable
        else -> PlaybackErrorReason.Unknown
    }
}

/**
 * Order in which quality levels are tried when a song is opened: lossless first, then the
 * next best ordinary levels, then every remaining platform level. This drives the automatic
 * downgrade when lossless is missing or unavailable.
 */
fun defaultPlayLevels(source: String): List<String> {
    val levels = SourceConfig.source(source)?.levels.orEmpty()
    if (levels.isEmpty()) return listOf("standard")
    val preferred = listOf("lossless", "exhigh", "standard", "bili192")
    val ordered = preferred.filter { it in levels } + levels.filter { it !in preferred }
    return ordered.distinct()
}

/**
 * Level chain used when a song starts playing with a preferred quality chosen in the
 * search tab: the chosen level (mapped onto the platform) first, then only lower levels.
 * Blank or unknown preferred levels fall back to [defaultPlayLevels].
 */
fun playLevelsFor(source: String, preferred: String?): List<String> {
    val base = defaultPlayLevels(source)
    if (preferred.isNullOrBlank()) return base
    val chosen = LevelPolicy.closestLevel(source, preferred) ?: return base
    return LevelPolicy.downgradeChain(source, chosen).ifEmpty { listOf(chosen) }
}

/** Options for the "default playback quality" setting: auto first, then highest to lowest. */
val PlaybackQualityOptions: List<String> = listOf("") + LevelPolicy.BATCH_LEVELS.reversed()

/** Index of [selected] in [PlaybackQualityOptions]; unknown or blank values map to auto. */
fun playbackQualityIndex(selected: String): Int =
    PlaybackQualityOptions.indexOf(selected).takeIf { it >= 0 } ?: 0

/** All selectable levels of a song's platform (every level is shown, none folded). */
fun selectableLevels(source: String): List<String> =
    SourceConfig.source(source)?.levels.orEmpty().ifEmpty { listOf("standard") }

/** Format milliseconds as m:ss, or h:mm:ss for very long tracks. */
fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** True when [other] is the same song on the same platform. */
fun SongItem.isSameSongAs(other: SongItem?): Boolean =
    other != null && source == other.source && rid == other.rid

/**
 * Whether releasing an upward pull on the playback capsule should open the full player:
 * a quick upward fling always opens, a downward fling always falls back, otherwise the
 * pull has to pass a quarter of the travel distance.
 */
fun shouldExpandFromPull(progress: Float, velocityY: Float, flingThreshold: Float = 1_000f): Boolean =
    when {
        velocityY <= -flingThreshold -> true
        velocityY >= flingThreshold -> false
        else -> progress >= 0.25f
    }

/**
 * Direction of a completed capsule swipe: 1 = next song (swipe left), -1 = previous song
 * (swipe right), 0 = not far enough or no song that way. Halcyon uses a fixed pixel
 * threshold instead of a share of the capsule width.
 */
fun capsuleSwipeDirection(
    dragPx: Float,
    thresholdPx: Float,
    hasNext: Boolean,
    hasPrevious: Boolean,
): Int = when {
    dragPx <= -thresholdPx && hasNext -> 1
    dragPx >= thresholdPx && hasPrevious -> -1
    else -> 0
}

/** Index of the lyric line being sung at [positionMs], or -1 before the first line. */
fun lyricsIndexAt(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size - 1
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}
