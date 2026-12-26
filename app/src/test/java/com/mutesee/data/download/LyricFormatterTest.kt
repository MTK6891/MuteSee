package com.mutesee.data.download

import com.mutesee.core.source.LyricLine
import com.mutesee.core.source.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricFormatterTest {
    private val original = Lyrics(
        lines = listOf(
            LyricLine(1_000L, "故事的小黄花"),
            LyricLine(5_500L, "从出生那年就飘着"),
        ),
        timed = true,
        provider = "wy",
        translatedLines = listOf(
            LyricLine(1_000L, "The little yellow flower of the story"),
            LyricLine(5_600L, "Has been floating since the year I was born"),
        ),
    )

    @Test
    fun bilingualTimedLyricsEmitTranslationWithOriginalTimestamp() {
        val text = LyricFormatter.format(original, withTranslation = true)!!
        val lines = text.split("\n")
        assertEquals(4, lines.size)
        assertEquals("[00:01.00]故事的小黄花", lines[0])
        assertEquals("[00:01.00]The little yellow flower of the story", lines[1])
        assertEquals("[00:05.50]从出生那年就飘着", lines[2])
        assertEquals("[00:05.50]Has been floating since the year I was born", lines[3])
    }

    @Test
    fun withoutTranslationOnlyOriginalLinesRemain() {
        val text = LyricFormatter.format(original, withTranslation = false)!!
        assertEquals(2, text.split("\n").size)
        assertFalse(text.contains("yellow flower"))
        assertTrue(text.startsWith("[00:01.00]故事的小黄花"))
    }

    @Test
    fun untimedBilingualLyricsPairByIndex() {
        val plain = Lyrics(
            lines = listOf(LyricLine(0, "作词：某人"), LyricLine(0, "作曲：另一人")),
            timed = false,
            provider = "tx",
            translatedLines = listOf(LyricLine(0, "Lyrics: Someone"), LyricLine(0, "Music: Another")),
        )
        val text = LyricFormatter.format(plain, withTranslation = true)!!
        assertEquals(
            "作词：某人\nLyrics: Someone\n作曲：另一人\nMusic: Another",
            text,
        )
    }

    @Test
    fun noLyricsOrNoTranslationLinesYieldsOriginalText() {
        assertNull(LyricFormatter.format(null, true))
        val onlyOriginal = Lyrics(
            lines = listOf(LyricLine(2_000L, "hello")),
            timed = true,
            provider = "kg",
        )
        assertEquals("[00:02.00]hello", LyricFormatter.format(onlyOriginal, true))
        val nearOnly = onlyOriginal.copy(translatedLines = listOf(LyricLine(9_999L, "far away")))
        assertEquals("[00:02.00]hello", LyricFormatter.format(nearOnly, true))
    }

    @Test
    fun timestampsFormatMinutesSecondsAndCentiseconds() {
        assertEquals("[00:00.00]", LyricFormatter.timestamp(0))
        assertEquals("[01:02.34]", LyricFormatter.timestamp(62_349))
        assertEquals("[00:00.00]", LyricFormatter.timestamp(-5))
    }
}
