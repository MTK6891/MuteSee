package com.mutesee.data.download

import com.mutesee.core.source.LyricLine
import com.mutesee.core.source.Lyrics
import java.util.Locale

/**
 * Formats lyrics for embedding and `.lrc` files. When a translation is available and
 * requested, each translated line is emitted right after its original with the same
 * timestamp, the usual bilingual LRC layout.
 */
object LyricFormatter {
    fun format(lyrics: Lyrics?, withTranslation: Boolean): String? {
        if (lyrics == null || lyrics.lines.isEmpty()) return null
        val pairs = align(lyrics, withTranslation)
        if (pairs.isEmpty()) return null
        return if (lyrics.timed) {
            buildString {
                for ((original, translation) in pairs) {
                    val stamp = timestamp(original.timeMs)
                    append(stamp).append(original.text).append('\n')
                    if (translation != null && translation.text.isNotBlank()) {
                        append(stamp).append(translation.text).append('\n')
                    }
                }
            }.trimEnd()
        } else {
            pairs.joinToString("\n") { (original, translation) ->
                if (translation != null && translation.text.isNotBlank()) {
                    "${original.text}\n${translation.text}"
                } else {
                    original.text
                }
            }
        }
    }

    fun timestamp(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val totalSeconds = safe / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val centis = (safe % 1000) / 10
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
    }

    private fun align(lyrics: Lyrics, withTranslation: Boolean): List<Pair<LyricLine, LyricLine?>> {
        val originals = lyrics.lines
        if (!withTranslation || lyrics.translatedLines.isEmpty()) {
            return originals.map { it to null }
        }
        if (!lyrics.timed) {
            val translations = lyrics.translatedLines
            return originals.mapIndexed { index, line -> line to translations.getOrNull(index) }
        }
        val byTime = lyrics.translatedLines.associateBy({ it.timeMs }, { it })
        return originals.map { line ->
            val exact = byTime[line.timeMs]
            val near = exact ?: lyrics.translatedLines.minByOrNull { kotlin.math.abs(it.timeMs - line.timeMs) }
                ?.takeIf { kotlin.math.abs(it.timeMs - line.timeMs) <= 500L }
            line to near
        }
    }
}
