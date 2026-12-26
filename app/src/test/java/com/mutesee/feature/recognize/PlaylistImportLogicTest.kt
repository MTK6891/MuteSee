package com.mutesee.feature.recognize

import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.MatchOutcome
import com.mutesee.core.source.MatchResult
import com.mutesee.core.source.MatchStatus
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.imports.ImportKind
import com.mutesee.core.source.imports.ImportPlatform
import com.mutesee.core.source.imports.ImportedPlaylist
import com.mutesee.core.source.imports.TextPlaylistResult
import com.mutesee.core.source.imports.TextPlaylistSong
import com.mutesee.data.playlist.PLAYLIST_PLATFORM_TEXT
import com.mutesee.data.playlist.SavedPlaylistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistImportLogicTest {
    private fun song(source: String = "wy", rid: String = "1", name: String = "Song", artist: String = "Artist") =
        SongItem(source = source, rid = rid, name = name, artist = artist)

    @Test
    fun onlyTextCarryingHttpUrlIsTreatedAsShareLink() {
        assertTrue(looksLikeLinkInput("分享 https://music.163.com/playlist?id=1 给你"))
        assertTrue(looksLikeLinkInput("HTTP://example.com/x"))
        assertFalse(looksLikeLinkInput("晴天 - 周杰伦\n七里香 - 周杰伦"))
        assertFalse(looksLikeLinkInput("#EXTM3U\n#EXTINF:269,周杰伦 - 晴天"))
    }

    @Test
    fun importedPlaylistBecomesPreviewWithPlatformAndTruncation() {
        val playlist = ImportedPlaylist(
            platform = ImportPlatform.WY,
            kind = ImportKind.PLAYLIST,
            title = "My list",
            coverUrl = "cover",
            sourceUrl = "https://music.163.com/playlist?id=1",
            songs = listOf(song()),
            totalCount = 5,
        )
        val preview = previewFromImported(playlist)
        assertEquals("wy", preview.platformId)
        assertEquals(ImportKind.PLAYLIST, preview.kind)
        assertEquals("cover", preview.coverUrl)
        assertEquals("https://music.163.com/playlist?id=1", preview.sourceUrl)
        assertTrue(preview.truncated)
        assertFalse(preview.fromText)
        assertFalse(preview.saved)
        assertEquals(0, preview.skippedCount)
    }

    @Test
    fun textPreviewCountsSkippedAndDropsDuplicateMatches() {
        val parsed = TextPlaylistResult(
            title = "Text list",
            songs = listOf(
                TextPlaylistSong("A", "X"),
                TextPlaylistSong("B", "Y"),
                TextPlaylistSong("C", "Z"),
                TextPlaylistSong("D", "W"),
            ),
            totalCount = 6,
        )
        val matched = listOf(
            song("wy", "1", "A", "X"),
            null,
            song("wy", "1", "A", "X"),
            song("tx", "2", "D", "W"),
        )
        val preview = previewFromText(parsed, matched)
        assertEquals(listOf("1", "2"), preview.songs.map { it.rid })
        assertEquals(2, preview.skippedCount)
        assertTrue(preview.truncated)
        assertEquals(PLAYLIST_PLATFORM_TEXT, preview.platformId)
        assertTrue(preview.fromText)
        assertEquals("Text list", preview.title)
    }

    @Test
    fun textPreviewFallsBackToFileNameWithoutExtension() {
        val parsed = TextPlaylistResult("", listOf(TextPlaylistSong("A", "X")))
        val preview = previewFromText(parsed, listOf(song()), "我的歌单.m3u")
        assertEquals("我的歌单", preview.title)
        assertFalse(preview.truncated)
        assertEquals(0, preview.skippedCount)
    }

    @Test
    fun confidentMatchAcceptsOnlyMatchedStatus() {
        val best = MatchCandidate(song(), 0.9)
        assertEquals(
            "1",
            confidentMatchSong(MatchOutcome(MatchResult(listOf(best), MatchStatus.Matched)))?.rid,
        )
        assertNull(confidentMatchSong(MatchOutcome(MatchResult(listOf(best), MatchStatus.NeedsConfirm))))
        assertNull(confidentMatchSong(MatchOutcome(MatchResult(emptyList(), MatchStatus.Unmatched))))
        assertNull(confidentMatchSong(null))
    }

    @Test
    fun savedEntityRestoresPreviewWithSavedId() {
        val entity = SavedPlaylistEntity(
            id = "p1",
            title = "Fav",
            platform = "kw",
            kind = "track",
            coverUrl = "c",
            sourceUrl = "",
            songsJson = "[]",
            songCount = 1,
            createdAt = 1L,
            updatedAt = 2L,
        )
        val preview = previewFromSaved(entity, listOf(song("kw", "9")))
        assertEquals("p1", preview.savedId)
        assertTrue(preview.saved)
        assertEquals("Fav", preview.title)
        assertEquals("kw", preview.platformId)
        assertEquals(ImportKind.TRACK, preview.kind)
        assertFalse(preview.fromText)
        assertFalse(preview.truncated)
        assertEquals(0, preview.skippedCount)
    }
}
