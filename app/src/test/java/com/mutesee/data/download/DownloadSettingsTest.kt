package com.mutesee.data.download

import com.mutesee.data.AppSettings
import com.mutesee.data.SettingsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSettingsTest {
    @Test
    fun defaultsMatchTheDownloadSpec() {
        val settings = AppSettings()
        assertTrue(settings.embedLyrics)
        assertFalse(settings.saveLyricFile)
        assertTrue(settings.lyricsWithTranslation)
        assertTrue(settings.embedCover)
        assertFalse(settings.saveCoverFile)
        assertTrue(settings.overwriteExisting)
        assertEquals("title_artist", settings.namingPreset)
        assertEquals("", settings.downloadFolderUri)
        assertTrue(settings.autoDowngrade)
    }

    @Test
    fun codecKeepsDownloadSettingsAndOldJsonFallsBackToDefaults() {
        val custom = AppSettings(
            embedLyrics = false,
            saveLyricFile = true,
            lyricsWithTranslation = false,
            embedCover = false,
            saveCoverFile = true,
            overwriteExisting = false,
            namingPreset = "artist_title",
            downloadFolderUri = "content://tree/test",
            autoDowngrade = false,
        )
        val decoded = SettingsCodec.decode(SettingsCodec.encode(custom))
        assertEquals(custom.copy(navOrder = "", navHidden = "", homeOrder = "", homeHidden = ""), decoded)

        val legacy = SettingsCodec.decode("""{"welcomeCompleted":true}""")
        assertTrue(legacy.embedLyrics)
        assertTrue(legacy.overwriteExisting)
        assertEquals("title_artist", legacy.namingPreset)
    }

    @Test
    fun optionsMapNamingPresetAndCustomFolder() {
        val options = AppSettings(
            namingPreset = "artist_title",
            downloadFolderUri = "content://tree/abc",
            saveCoverFile = true,
        ).toDownloadOptions()
        assertEquals(NamingPreset.ArtistTitle, options.namingPreset)
        assertTrue(options.customFolder)
        assertTrue(options.saveCoverFile)
        assertFalse(AppSettings().toDownloadOptions().customFolder)
    }
}
