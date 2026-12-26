package com.mutesee.core.source.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPlaylistParserTest {
    @Test
    fun plainLinesUseTitleArtistOrderAndIgnoreIndexes() {
        val text = """
            晴天 - 周杰伦
            1. 夜曲 - 周杰伦
            2、稻香 - 周杰伦
            • 七里香 - 周杰伦
            简单爱
        """.trimIndent()
        val result = TextPlaylistParser.parse(text)
        assertEquals(
            listOf(
                TextPlaylistSong("晴天", "周杰伦"),
                TextPlaylistSong("夜曲", "周杰伦"),
                TextPlaylistSong("稻香", "周杰伦"),
                TextPlaylistSong("七里香", "周杰伦"),
                TextPlaylistSong("简单爱", ""),
            ),
            result.songs,
        )
        assertFalse(result.truncated)
    }

    @Test
    fun supportsDashVariantsAndTabs() {
        val result = TextPlaylistParser.parse(
            "夜曲 – 周杰伦\n稻香 — 周杰伦\n七里香\t周杰伦\n",
        )
        assertEquals(
            listOf(
                TextPlaylistSong("夜曲", "周杰伦"),
                TextPlaylistSong("稻香", "周杰伦"),
                TextPlaylistSong("七里香", "周杰伦"),
            ),
            result.songs,
        )
    }

    @Test
    fun parsesM3uExtinfWithArtistFirst() {
        val m3u = """
            #EXTM3U
            #PLAYLIST:经典华语
            #EXTINF:269,周杰伦 - 晴天
            #EXTINF:-1,周杰伦 - 夜曲
            https://example.com/ignored-marker
        """.trimIndent()
        val result = TextPlaylistParser.parse(m3u)
        assertEquals("经典华语", result.title)
        assertEquals(
            listOf(
                TextPlaylistSong("晴天", "周杰伦", 269.0),
                TextPlaylistSong("夜曲", "周杰伦", null),
            ),
            result.songs,
        )
    }

    @Test
    fun titleFallsBackToFileNameAndBomIsStripped() {
        val result = TextPlaylistParser.parse("\uFEFF晴天 - 周杰伦", "我的收藏.txt")
        assertEquals("我的收藏", result.title)
        assertEquals("晴天", result.songs.single().title)
    }

    @Test
    fun removesDuplicatesWithinTheList() {
        val result = TextPlaylistParser.parse("晴天 - 周杰伦\n晴天 - 周杰伦\n夜曲 - 周杰伦")
        assertEquals(2, result.songs.size)
        assertEquals(2, result.totalCount)
        assertFalse(result.truncated)
    }

    @Test
    fun capsAtFiveHundredSongsAndReportsTruncation() {
        val text = (1..520).joinToString("\n") { "Song $it - Artist $it" }
        val result = TextPlaylistParser.parse(text)
        assertEquals(TextPlaylistParser.MAX_SONGS, result.songs.size)
        assertEquals(520, result.totalCount)
        assertTrue(result.truncated)
    }

    @Test
    fun emptyOrCommentOnlyInputYieldsNoSongs() {
        val result = TextPlaylistParser.parse("#EXTM3U\n\n# just a comment\n")
        assertTrue(result.songs.isEmpty())
        assertFalse(result.truncated)
    }
}
