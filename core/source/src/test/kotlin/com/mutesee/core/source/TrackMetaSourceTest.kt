package com.mutesee.core.source

import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMetaSourceTest {

    @Test
    fun neteaseParsesDetailFields() = runBlocking {
        // EAPI returns an object with a "songs" array; fields are inside.
        val detail = """
            {"code":200,"songs":[{
              "name":"晴天","no":3,"disc":1,"genre":"流行",
              "album":{"name":"叶惠美","publishTime":1059465600000,
                       "artist":{"name":"周杰伦"}},
              "artists":[{"name":"周杰伦"}],
              "musicInfo":{"composers":[{"name":"周杰伦"}],"lyricists":[{"name":"方文山"}]}
            }]}
        """.trimIndent()
        val transport = FakeTransport { req ->
            if (req.url.contains("eapi")) HttpResponse(200, detail) else HttpResponse(200, "{}")
        }
        val meta = TrackMetaSource(transport).fetch(SongItem("wy", "1", "晴天"))
        assertEquals("周杰伦", meta.albumArtist)
        assertEquals("3", meta.trackNumber)
        assertEquals("1", meta.discNumber)
        assertEquals("周杰伦", meta.composer)
        assertEquals("方文山", meta.lyricist)
        assertEquals("流行", meta.genre)
        assertTrue(meta.date.startsWith("2003"))
    }

    @Test
    fun qqParsesDetailFields() = runBlocking {
        val detail = """
            {"data":[{"track":5,"disc":1,"language":"国语","genre":"流行",
              "album":{"time_public":"2003-07-31"}}]}
        """.trimIndent()
        val transport = FakeTransport { HttpResponse(200, detail) }
        val meta = TrackMetaSource(transport).fetch(SongItem("tx", "abc", "晴天"))
        assertEquals("2003-07-31", meta.date)
        assertEquals("5", meta.trackNumber)
        assertEquals("1", meta.discNumber)
        assertEquals("国语", meta.language)
    }

    @Test
    fun unknownSourceReturnsEmptyMeta() = runBlocking {
        val transport = FakeTransport { HttpResponse(200, "{}") }
        val meta = TrackMetaSource(transport).fetch(SongItem("bili", "x", "歌"))
        assertTrue(meta.isEmpty)
    }

    @Test
    fun malformedResponseReturnsEmptyInsteadOfThrowing() = runBlocking {
        val transport = FakeTransport { HttpResponse(500, "not json") }
        val meta = TrackMetaSource(transport).fetch(SongItem("wy", "1", "歌"))
        assertTrue(meta.isEmpty)
    }

    @Test
    fun trackMetaMergePrefersExistingValues() {
        val a = TrackMeta(albumArtist = "甲", date = "2020", trackNumber = "1")
        val b = TrackMeta(albumArtist = "乙", date = "", genre = "流行")
        val merged = a.merge(b)
        assertEquals("甲", merged.albumArtist)
        assertEquals("2020", merged.date)
        assertEquals("1", merged.trackNumber)
        assertEquals("流行", merged.genre)
    }
}
