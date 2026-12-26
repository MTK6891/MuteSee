package com.mutesee.core.source

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class LyricsTest {

    @Test
    fun lrcParserReadsTimestampsFractionsOffsetAndEntities() {
        val raw = """
            [ti:晴天]
            [ar:周杰伦]
            [offset:500]
            [00:29.23]故事的小黄花
            [00:32.6][00:33.123]从出生那年就飘着 &amp; 长大
            [00:36]童年的荡秋千
        """.trimIndent()
        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.timed)
        assertEquals(4, parsed.lines.size)
        assertEquals(28_730L, parsed.lines[0].timeMs)
        assertEquals("故事的小黄花", parsed.lines[0].text)
        assertEquals(32_100L, parsed.lines[1].timeMs)
        assertEquals(32_623L, parsed.lines[2].timeMs)
        assertEquals("从出生那年就飘着 & 长大", parsed.lines[1].text)
        assertEquals("童年的荡秋千", parsed.lines[3].text)
        assertEquals(35_500L, parsed.lines[3].timeMs)
    }

    @Test
    fun lrcParserKeepsPlainTextWhenNoTimestampsExist() {
        val parsed = LrcParser.parse("作词：某人\n作曲：另一人\n\n")
        assertFalse(parsed.timed)
        assertEquals(listOf("作词：某人", "作曲：另一人"), parsed.lines.map { it.text })
        assertTrue(parsed.lines.all { it.timeMs == 0L })
    }

    @Test
    fun base64CodecDecodesUtf8Content() {
        val original = "[00:01.00]故事的小黄花"
        val encoded = Base64.getEncoder().encodeToString(original.toByteArray(Charsets.UTF_8))
        assertEquals(original, Base64Codec.decode(encoded)?.decodeToString())
        assertNull(Base64Codec.decode("不是base64"))
    }

    @Test
    fun kuwoLyricsComeFromSongInfoAndLrcEndpoint() = runTest {
        val transport = FakeTransport { req ->
            assertTrue(req.url.startsWith("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=228908"))
            jsonResponse(
                """{"data":{"lrclist":[
                    {"time":"0.0","lineLyric":"晴天 - 周杰伦"},
                    {"time":"29.23","lineLyric":"故事的小黄花"},
                    {"time":"32.65","lineLyric":""}
                ]}}""",
            )
        }
        val source = LyricsSource(transport, clock = { 1_000L })
        val lyrics = source.fetch(SongItem(source = "kw", rid = "228908", name = "晴天", artist = "周杰伦"))
        assertNotNull(lyrics)
        assertEquals("kw", lyrics!!.provider)
        assertTrue(lyrics.timed)
        assertEquals(listOf("晴天 - 周杰伦", "故事的小黄花"), lyrics.lines.map { it.text })
        assertEquals(29_230L, lyrics.lines[1].timeMs)
    }

    @Test
    fun neteaseLyricsParseLrcFieldAndCacheResult() = runTest {
        val transport = FakeTransport { req ->
            assertTrue(req.url.startsWith("https://music.163.com/api/song/lyric?id=186016"))
            jsonResponse("""{"lrc":{"lyric":"[00:01.00]故事的小黄花\n[00:03.50]从出生那年就飘着"}}""")
        }
        val source = LyricsSource(transport, clock = { 1_000L })
        val song = SongItem(source = "wy", rid = "186016", name = "晴天", artist = "周杰伦")
        val first = source.fetch(song)
        val second = source.fetch(song)
        assertEquals("wy", first?.provider)
        assertEquals(2, first?.lines?.size)
        assertEquals(first, second)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun qqLyricsFallBackWhenEmptyAndKugouBase64IsDecoded() = runTest {
        val lrc = "[00:10.00]故事的小黄花\n[00:12.00]从出生那年就飘着"
        val encoded = Base64.getEncoder().encodeToString(lrc.toByteArray(Charsets.UTF_8))
        val transport = FakeTransport { req ->
            when {
                req.url.contains("c.y.qq.com") -> jsonResponse("""{"retcode":0,"lyric":""}""")
                req.url.contains("krcs.kugou.com") -> jsonResponse(
                    """{"status":200,"candidates":[{"id":"854124555","accesskey":"ABC"}]}""",
                )
                req.url.contains("lyrics.kugou.com") -> jsonResponse("""{"status":200,"content":"$encoded"}""")
                else -> jsonResponse("", status = 404)
            }
        }
        val source = LyricsSource(transport, clock = { 1_000L })
        val lyrics = source.fetch(SongItem(source = "tx", rid = "0039MnYb0qxYhV", name = "晴天", artist = "周杰伦"))
        assertNotNull(lyrics)
        assertEquals("kg", lyrics!!.provider)
        assertEquals(2, lyrics.lines.size)
        assertEquals("故事的小黄花", lyrics.lines[0].text)
        assertEquals(10_000L, lyrics.lines[0].timeMs)
        assertTrue(transport.requests.any { it.url.contains("c.y.qq.com") })
        assertTrue(transport.requests.any { it.url.contains("krcs.kugou.com") })
    }

    @Test
    fun noLyricsAnywhereReturnsNull() = runTest {
        val transport = FakeTransport { jsonResponse("{}") }
        val source = LyricsSource(transport, clock = { 1_000L })
        assertNull(source.fetch(SongItem(source = "qs", rid = "1", name = "x", artist = "y")))
    }
}
