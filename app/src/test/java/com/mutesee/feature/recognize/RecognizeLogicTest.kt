package com.mutesee.feature.recognize

import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizeLogicTest {
    private val song = SongItem(
        source = "kw",
        rid = "228908",
        name = "晴天",
        artist = "周杰伦",
        quality = emptyList(),
    )

    @Test
    fun candidatesSurviveJsonRoundTrip() {
        val candidates = listOf(MatchCandidate(song, 0.92), MatchCandidate(song.copy(rid = "2"), 0.5))
        val encoded = CandidateCodec.encode(candidates)
        val decoded = CandidateCodec.decode(encoded)
        assertEquals(candidates, decoded)
    }

    @Test
    fun brokenOrMissingCandidateJsonDecodesToEmptyList() {
        assertTrue(CandidateCodec.decode(null).isEmpty())
        assertTrue(CandidateCodec.decode("").isEmpty())
        assertTrue(CandidateCodec.decode("not json").isEmpty())
    }

    @Test
    fun onlyConfidentMatchesAreTickedByDefault() {
        val selected = setOf("a", "b")
        assertTrue("b" in selectionAfterMatch(selected, "b", "matched"))
        assertFalse("b" in selectionAfterMatch(selected, "b", TRACK_STATUS_NEEDS_CONFIRM))
        assertFalse("b" in selectionAfterMatch(selected, "b", TRACK_STATUS_UNMATCHED))
        assertTrue("a" in selectionAfterMatch(selected, "b", TRACK_STATUS_UNMATCHED))
    }

    @Test
    fun restoredBatchLevelPrefersSavedChoiceThenBatchThenDefault() {
        val levels = listOf("standard", "exhigh", "lossless", "hires", "atmos", "atmos_plus", "master")
        assertEquals(
            "master",
            restoredBatchLevel("master", levels, "lossless", listOf("lossless", "lossless")),
        )
        assertEquals(
            "exhigh",
            restoredBatchLevel(null, levels, "lossless", listOf("exhigh", "exhigh", "lossless", null)),
        )
        assertEquals(
            "standard",
            restoredBatchLevel("bogus", levels, "lossless", listOf(null, "", "standard")),
        )
        assertEquals(
            "lossless",
            restoredBatchLevel(null, levels, "lossless", listOf(null, "")),
        )
    }
}
