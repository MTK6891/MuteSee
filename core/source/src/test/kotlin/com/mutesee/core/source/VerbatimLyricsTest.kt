package com.mutesee.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerbatimLyricsTest {
    // Real Kugou KRC payload (song: 晴天 - 周杰伦), captured from the live endpoint.
    private val krcContent: String
        get() = javaClass.classLoader!!.getResourceAsStream("sample_qing_tian.krc.b64")
            .use { it.readBytes().toString(Charsets.UTF_8).trim() }

    @Test
    fun decryptsRealKrcPayload() {
        val text = VerbatimLyrics.decryptKrc(krcContent)
        assertTrue(text.contains("[0,2047]"))
        assertTrue(text.contains("<0,255,0>"))
        assertTrue(text.contains("周"))
        assertFalse(text.isEmpty())
    }

    @Test
    fun parsesRealKrcIntoWordTimings() {
        val parsed = VerbatimLyrics.parseKrc(krcContent)
        assertFalse(parsed.isEmpty)
        assertTrue(parsed.hasWords)
        val first = parsed.lines.first()
        assertEquals(0L, first.timeMs)
        assertTrue(first.words.isNotEmpty())
        assertEquals("周", first.words.first().text)
        assertEquals(0L, first.words.first().startMs)
        assertTrue(first.words.first().endMs > first.words.first().startMs)
    }

    @Test
    fun parsesSyntheticKrcWithWordOffsets() {
        val krc = "[0,1000]<0,200,0>你<200,200,0>好<400,200,0>世<600,200,0>界"
        val parsed = VerbatimLyrics.parseKrcText(krc)
        assertEquals(1, parsed.lines.size)
        val words = parsed.lines.first().words
        assertEquals(4, words.size)
        assertEquals("你", words[0].text)
        assertEquals(0L, words[0].startMs)
        assertEquals(200L, words[0].endMs)
        assertEquals(200L, words[1].startMs)
        assertEquals(400L, words[1].endMs)
        assertEquals("你好世界", parsed.lines.first().text)
    }

    @Test
    fun parsesNeteaseYrc() {
        val yrc = "[0,1000](0,200,0)你(200,200,0)好(400,200,0)世(600,200,0)界"
        val parsed = VerbatimLyrics.parseYrc(yrc)
        assertEquals(1, parsed.lines.size)
        assertEquals(4, parsed.lines.first().words.size)
        assertEquals("你好世界", parsed.lines.first().text)
    }

    @Test
    fun serializesToEnhancedLrc() {
        val krc = "[0,1000]<0,200,0>你<200,200,0>好<400,200,0>世<600,200,0>界"
        val parsed = VerbatimLyrics.parseKrcText(krc)
        val lrc = VerbatimLyrics.toEnhancedLrc(parsed)
        assertTrue(lrc != null)
        assertTrue(lrc!!.contains("[00:00.00]"))
        assertTrue(lrc.contains("<00:00.00,00:00.20>你"))
        assertTrue(lrc.contains("界"))
    }

    @Test
    fun emptyInputReturnsEmpty() {
        assertTrue(VerbatimLyrics.parseKrc("").isEmpty)
        assertTrue(VerbatimLyrics.parseYrc("").isEmpty)
    }
}
