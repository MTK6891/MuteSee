package com.mutesee.feature.recognize

import com.mutesee.core.source.SongItem
import com.mutesee.data.recognize.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportMergeTest {
    private fun song(source: String, rid: String, name: String = "Song $rid") =
        SongItem(source = source, rid = rid, name = name, artist = "Artist")

    private fun track(source: String?, rid: String?, name: String = "Track $rid") = TrackEntity(
        id = "t-$source-$rid-$name",
        batchId = "batch",
        rawText = null,
        title = name,
        source = source,
        rid = rid,
        createdAt = 1L,
    )

    @Test
    fun freshSongsSkipExistingAndDuplicates() {
        val existing = trackIdentityKeys(listOf(track("wy", "1"), track("tx", "AAA")))
        val incoming = listOf(
            song("wy", "1"),
            song("wy", "2"),
            song("wy", "2"),
            song("tx", "AAA"),
            song("tx", "BBB"),
        )
        val fresh = freshImportedSongs(existing, incoming)
        assertEquals(listOf("2", "BBB"), fresh.map { it.rid })
        assertEquals(listOf("wy", "tx"), fresh.map { it.source })
    }

    @Test
    fun sameRidOnDifferentPlatformIsNotADuplicate() {
        val existing = trackIdentityKeys(listOf(track("wy", "123")))
        val fresh = freshImportedSongs(existing, listOf(song("kw", "123"), song("wy", "123")))
        assertEquals(listOf("kw" to "123"), fresh.map { it.source to it.rid })
    }

    @Test
    fun tracksWithoutIdentityDoNotBlockImport() {
        val tracks = listOf(
            track(null, null),
            track("wy", null),
            track("", "9"),
            track("kg", "  "),
            track("kg", "HASH1"),
        )
        assertEquals(setOf("kg" to "HASH1"), trackIdentityKeys(tracks))
    }

    @Test
    fun replaceDeduplicatesItsOwnListAndDropsBlankSongs() {
        val fresh = freshImportedSongs(
            emptySet(),
            listOf(song("qs", "1"), song("qs", "1"), song("qs", "2"), SongItem(source = "", rid = "3", name = "x")),
        )
        assertEquals(listOf("1", "2"), fresh.map { it.rid })
    }

    @Test
    fun allDuplicatesLeaveNothingFresh() {
        val existing = trackIdentityKeys(listOf(track("kw", "5"), track("kw", "6")))
        val fresh = freshImportedSongs(existing, listOf(song("kw", "5"), song("kw", "6")))
        assertTrue(fresh.isEmpty())
    }
}
