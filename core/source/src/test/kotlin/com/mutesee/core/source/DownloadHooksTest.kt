package com.mutesee.core.source

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHooksTest {
    @Test
    fun neteaseLyricsIncludeTranslationLines() = runTest {
        val transport = FakeTransport { req ->
            assertTrue(req.url.startsWith("https://music.163.com/api/song/lyric"))
            jsonResponse(
                """{
                    "lrc":{"lyric":"[00:01.00]故事的小黄花\n[00:03.50]从出生那年就飘着"},
                    "tlyric":{"lyric":"[00:01.00]The little yellow flower of the story\n[00:03.60]Has been floating since I was born"}
                }""",
            )
        }
        val source = LyricsSource(transport, clock = { 1_000L })
        val lyrics = source.fetch(SongItem(source = "wy", rid = "186016", name = "晴天", artist = "周杰伦"))
        assertNotNull(lyrics)
        assertTrue(lyrics!!.hasTranslation)
        assertEquals(listOf("The little yellow flower of the story", "Has been floating since I was born"), lyrics.translatedLines.map { it.text })
        assertEquals(1_000L, lyrics.translatedLines[0].timeMs)
    }

    @Test
    fun qqLyricsIncludeTranslationLines() = runTest {
        val transport = FakeTransport { req ->
            assertTrue(req.url.startsWith("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"))
            jsonResponse("""{"lyric":"[00:02.00]你好","trans":"[00:02.00]Hello"}""")
        }
        val source = LyricsSource(transport, clock = { 1_000L })
        val lyrics = source.fetch(SongItem(source = "tx", rid = "mid1", name = "你好", artist = "某人"))
        assertNotNull(lyrics)
        assertEquals("tx", lyrics!!.provider)
        assertEquals(listOf("Hello"), lyrics.translatedLines.map { it.text })
    }

    @Test
    fun lyricsWithoutTranslationKeepEmptyTranslatedLines() = runTest {
        val transport = FakeTransport {
            jsonResponse("""{"lrc":{"lyric":"[00:01.00]纯音乐"},"nolyric":false}""")
        }
        val lyrics = LyricsSource(transport, clock = { 1_000L })
            .fetch(SongItem(source = "wy", rid = "2", name = "纯音乐", artist = ""))
        assertNotNull(lyrics)
        assertTrue(lyrics!!.translatedLines.isEmpty())
    }

    @Test
    fun sourceEngineEvictsOneResolveCacheEntry() = runTest {
        var calls = 0
        val transport = FakeTransport { req ->
            calls++
            assertTrue(req.url.startsWith("https://gw.test/v1/music/resolve-url"))
            jsonResponse("""{"code":0,"traceId":"t","data":{"url":"https://cdn.test/a.mp3"}}""")
        }
        val engine = SourceEngine(
            transport = transport,
            clock = { 1_000L },
            gatewayBaseUrls = listOf("https://gw.test/v1"),
            gatewaySignSecret = "test-gateway-secret",
        )
        assertEquals("https://cdn.test/a.mp3", engine.resolve("kw", "9", "standard").url)
        engine.resolve("kw", "9", "standard")
        assertEquals(1, calls)

        engine.evictResolve("kw", "9", "standard")
        engine.resolve("kw", "9", "standard")
        assertEquals(2, calls)
    }

    @Test
    fun precheckInvalidateForcesFreshResolve() = runTest {
        var calls = 0
        val manager = PrecheckManager(
            resolve = { source, rid, level ->
                calls++
                ResolveResult(source = source, rid = rid, level = level, url = "https://cdn.test/$level.mp3")
            },
            clock = { 5_000L },
        )
        val request = PrecheckRequest("k", "kw", "1", "lossless")
        val first = manager.precheck(listOf(request), autoFallback = true)
        assertEquals(PrecheckState.Available, first.single().state)
        assertEquals(1, calls)

        manager.precheck(listOf(request), autoFallback = true)
        assertEquals(1, calls)

        manager.invalidate("kw", "1", "lossless")
        manager.precheck(listOf(request), autoFallback = true)
        assertEquals(2, calls)
    }
}
