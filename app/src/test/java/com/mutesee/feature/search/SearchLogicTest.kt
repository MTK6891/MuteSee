package com.mutesee.feature.search

import com.mutesee.core.source.QualityOption
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.SourceSearchOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchLogicTest {
    @Test fun latePlatformDoesNotInvalidateExistingKeys() {
        val first = listOf(song("kw", "5"), song("kw", "5"), song("a:b","c"), song("a","b:c"))
        val keys = searchRowKeys(first)
        assertEquals(keys.size, keys.distinct().size)
        assertEquals(keys, searchRowKeys(listOf(song("kg", "5")) + first).drop(1))
    }

    private fun song(source: String, rid: String, levels: List<String> = listOf("standard")) = SongItem(
        source = source,
        rid = rid,
        name = "Song $rid",
        artist = "Artist",
        quality = levels.map { QualityOption(level = it, quality = it) },
    )

    private fun outcome(source: String, items: List<SongItem>) = SourceSearchOutcome(
        source = source,
        result = SearchResult(
            source = source,
            page = 1,
            count = items.size,
            items = items,
            method = "test",
        ),
    )

    @Test
    fun summariesFollowFixedPlatformOrderWithStates() {
        val outcomes = mapOf(
            "kg" to outcome("kg", listOf(song("kg", "1"), song("kg", "2"))),
            "kw" to outcome("kw", listOf(song("kw", "3"))),
            "wy" to SourceSearchOutcome("wy", error = SourceException("boom", code = "NETWORK")),
        )

        val summaries = platformSummaries(outcomes, searching = true)

        assertEquals(listOf("kw", "kg", "wy", "tx", "qs", "bili", "mg"), summaries.map { it.id })
        assertEquals(PlatformSummary("kw", 1, PlatformLoadState.Ready), summaries[0])
        assertEquals(PlatformSummary("kg", 2, PlatformLoadState.Ready), summaries[1])
        assertEquals(PlatformSummary("wy", null, PlatformLoadState.Failed), summaries[2])
        assertEquals(PlatformSummary("tx", null, PlatformLoadState.Pending), summaries[3])
        assertEquals(3, totalSongCount(summaries))
    }

    @Test
    fun finishedSearchTreatsMissingPlatformsAsFailed() {
        val summaries = platformSummaries(emptyMap(), searching = false)
        assertEquals(7, summaries.size)
        assertEquals(true, summaries.all { it.state == PlatformLoadState.Failed })
    }

    @Test
    fun allSongsKeepsPlatformOrderAndPlainPlatformReadsOneBucket() {
        val outcomes = mapOf(
            "kw" to outcome("kw", listOf(song("kw", "a"))),
            "bili" to outcome("bili", listOf(song("bili", "b"), song("bili", "c"))),
            "mg" to outcome("mg", listOf(song("mg", "d"))),
            "wy" to SourceSearchOutcome("wy", error = SourceException("x", code = "NETWORK")),
        )

        assertEquals(listOf("a", "b", "c", "d"), allSongs(outcomes).map { it.rid })
        assertEquals(listOf("b", "c"), platformSongs(outcomes, "bili").map { it.rid })
        assertEquals(emptyList<SongItem>(), platformSongs(outcomes, "wy"))
    }

    @Test
    fun highestLevelUsesPlatformPreferenceAndFallsBackToSongQuality() {
        val kw = song("kw", "1", listOf("standard", "lossless", "atmos"))
        assertEquals("atmos", songHighestLevel(kw))

        val bili = song("bili", "1", listOf("bili192"))
        assertEquals("bili192", songHighestLevel(bili))

        val noQuality = SongItem(source = "kw", rid = "2", name = "None")
        assertNull(songHighestLevel(noQuality))

        val unknownLevel = song("kw", "3", listOf("bogus"))
        assertEquals("bogus", songHighestLevel(unknownLevel))
    }

    @Test
    fun qualityOptionsFollowPlatformLevelsHighestFirst() {
        assertEquals(
            listOf("master", "atmos_plus", "atmos", "lossless", "exhigh", "standard"),
            searchQualityOptions("kw"),
        )
        val all = searchQualityOptions(ALL_PLATFORMS)
        assertTrue(all.containsAll(listOf("standard", "lossless", "master", "jymaster", "bili192")))
        assertEquals(all.distinct(), all)
        // Highest tiers come before lower ones across the merged list.
        assertTrue(all.indexOf("master") < all.indexOf("standard"))
    }

    @Test
    fun effectiveQualityDropsLevelsTheShownPlatformDoesNotHave() {
        assertNull(effectiveSearchQuality("kw", ""))
        assertEquals("lossless", effectiveSearchQuality("tx", "lossless"))
        assertNull(effectiveSearchQuality("tx", "master"))
        assertEquals("master", effectiveSearchQuality(ALL_PLATFORMS, "master"))
        assertNull(effectiveSearchQuality(ALL_PLATFORMS, " "))
    }

    @Test
    fun downloadLevelUsesSelectionOrHighestAvailable() {
        val kw = song("kw", "1", listOf("standard", "exhigh", "lossless"))
        assertEquals("exhigh", searchDownloadLevel(kw, "exhigh"))
        assertEquals("lossless", searchDownloadLevel(kw, null))
        assertEquals("lossless", searchDownloadLevel(kw, ""))
        // A level the platform lacks maps to the closest one it lists.
        val bili = song("bili", "2", listOf("bili192"))
        assertEquals("bili192", searchDownloadLevel(bili, "master"))
    }
}
