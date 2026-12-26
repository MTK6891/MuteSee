package com.mutesee.core.source

import java.util.Locale

/**
 * Picks where a 30-second chorus preview should start.
 *
 * Chorus lines repeat several times in a song, so the earliest sung line among the most
 * frequently repeated lyrics marks the first chorus. When lyrics are missing or not
 * line-synced we fall back to roughly a third of the track, where the first chorus of most
 * pop songs sits.
 */
object ChorusLocator {
    const val PREVIEW_LENGTH_MS = 30_000L
    const val LEAD_IN_MS = 1_500L

    private val NOISE = Regex("[\\s\\p{Punct}，。！？、；：\"“”‘’（）()【】《》~～·•…—–-]+")

    private fun normalize(line: String): String = NOISE.replace(line, "").lowercase(Locale.ROOT)

    fun startMs(lyrics: Lyrics?, durationMs: Long): Long {
        val total = durationMs.coerceAtLeast(0L)
        if (lyrics != null && lyrics.timed) {
            val timed = lyrics.lines.filter { it.timeMs > 0 && normalize(it.text).isNotEmpty() }
            if (timed.isNotEmpty()) {
                val counts = HashMap<String, Int>()
                for (line in timed) {
                    val key = normalize(line.text)
                    if (key.length >= 4) counts[key] = (counts[key] ?: 0) + 1
                }
                val maxCount = counts.values.maxOrNull() ?: 0
                if (maxCount >= 2) {
                    val chorusKeys = counts.filterValues { it == maxCount }.keys
                    val firstChorus = timed.firstOrNull { normalize(it.text) in chorusKeys }
                    if (firstChorus != null) {
                        val start = (firstChorus.timeMs - LEAD_IN_MS).coerceAtLeast(0L)
                        return clampToTrack(start, total)
                    }
                }
            }
        }
        return fallbackStart(total)
    }

    fun fallbackStart(durationMs: Long): Long {
        if (durationMs <= 0L) return PREVIEW_LENGTH_MS
        return clampToTrack((durationMs * 0.33).toLong(), durationMs)
    }

    private fun clampToTrack(start: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return start.coerceAtLeast(0L)
        val latest = (durationMs - PREVIEW_LENGTH_MS).coerceAtLeast(0L)
        return start.coerceIn(0L, latest)
    }
}
