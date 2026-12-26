package com.mutesee.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNamingTest {
    @Test
    fun sanitizeRejectsIllegalCharactersAndTrimsDots() {
        assertEquals("A_B_C_D", DownloadNaming.sanitize("A/B\\C:D"))
        assertEquals("a_b", DownloadNaming.sanitize("  a?b  "))
        assertEquals("song", DownloadNaming.sanitize("..song.."))
        assertEquals("A B", DownloadNaming.sanitize("A   B"))
    }

    @Test
    fun baseNameFollowsPresetAndHandlesMissingArtist() {
        assertEquals("晴天 - 周杰伦", DownloadNaming.baseName("晴天", "周杰伦", NamingPreset.TitleArtist))
        assertEquals("周杰伦 - 晴天", DownloadNaming.baseName("晴天", "周杰伦", NamingPreset.ArtistTitle))
        assertEquals("晴天", DownloadNaming.baseName("晴天", "", NamingPreset.ArtistTitle))
        assertEquals("Unknown", DownloadNaming.baseName(" ", "", NamingPreset.TitleArtist))
        assertEquals("A_B - C", DownloadNaming.baseName("A/B", "C", NamingPreset.TitleArtist))
    }

    @Test
    fun overwriteOnReusesPlainNameAndOffFindsFirstFreeSuffix() {
        val taken = setOf("song.mp3", "song (1).mp3")
        assertEquals(
            "song.mp3",
            DownloadNaming.chooseName("song", "mp3", overwrite = true) { it in taken },
        )
        assertEquals(
            "song (2).mp3",
            DownloadNaming.chooseName("song", "mp3", overwrite = false) { it in taken },
        )
        assertEquals(
            "fresh.flac",
            DownloadNaming.chooseName("fresh", "flac", overwrite = false) { false },
        )
    }

    @Test
    fun sidecarsShareTheAudioStemIncludingNumberedSuffix() {
        assertEquals("晴天 - 周杰伦 (1).lrc", DownloadNaming.lrcName("晴天 - 周杰伦 (1).flac"))
        assertEquals("晴天 - 周杰伦 (1).jpg", DownloadNaming.coverName("晴天 - 周杰伦 (1).flac"))
        assertEquals("noext", DownloadNaming.stem("noext"))
    }

    @Test
    fun presetParsingFallsBackToTitleArtist() {
        assertEquals(NamingPreset.TitleArtist, NamingPreset.fromKey("title_artist"))
        assertEquals(NamingPreset.ArtistTitle, NamingPreset.fromKey("artist_title"))
        assertEquals(NamingPreset.TitleArtist, NamingPreset.fromKey("unknown"))
        assertEquals(NamingPreset.TitleArtist, NamingPreset.fromKey(null))
    }
}
