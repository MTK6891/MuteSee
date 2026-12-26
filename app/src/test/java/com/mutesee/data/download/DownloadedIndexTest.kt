package com.mutesee.data.download

import com.mutesee.core.source.SongIdentity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadedIndexTest {
    @Test
    fun matchesAcrossSourcesByTitleAndArtist() {
        val index = DownloadedIndex(
            keys = setOf("kw:123"),
            songs = setOf(SongIdentity.key("Hello - Adele", "Adele")),
        )
        assertTrue(index.contains("kw", "123", "Whatever", "Whoever"))
        assertTrue(index.contains("tx", "999", "  hello - adele ", "ADELE"))
        assertFalse(index.contains("tx", "999", "Hello", "Someone Else"))
        assertFalse(index.contains("tx", "999", "Another Song", "Adele"))
    }

    @Test
    fun blankArtistDoesNotCollide() {
        val index = DownloadedIndex(songs = setOf(SongIdentity.key("Only Title", "")))
        assertFalse(index.contains("kw", "", "Other", ""))
        assertTrue(index.contains("kw", "", "only title", ""))
    }
}
