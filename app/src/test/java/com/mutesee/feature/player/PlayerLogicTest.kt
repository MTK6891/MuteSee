package com.mutesee.feature.player

import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.LyricLine
import com.mutesee.core.source.SourceException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {
    @Test
    fun defaultLevelsStartAtLosslessThenStepDown() {
        assertEquals(
            listOf("lossless", "exhigh", "standard", "atmos", "atmos_plus", "master"),
            defaultPlayLevels("kw"),
        )
        assertEquals(
            listOf("lossless", "exhigh", "standard", "sur", "jymaster"),
            defaultPlayLevels("tx"),
        )
        assertEquals(listOf("bili192"), defaultPlayLevels("bili"))
        assertEquals(listOf("standard"), defaultPlayLevels("mg"))
        assertEquals(listOf("standard"), defaultPlayLevels("unknown"))
    }

    @Test
    fun selectableLevelsContainEveryPlatformLevel() {
        assertEquals(6, selectableLevels("kw").size)
        assertEquals(7, selectableLevels("wy").size)
        assertEquals(listOf("bili192"), selectableLevels("bili"))
    }

    @Test
    fun timeFormattingCoversMinutesAndHours() {
        assertEquals("0:00", formatTime(0))
        assertEquals("0:00", formatTime(-50))
        assertEquals("1:05", formatTime(65_000))
        assertEquals("4:29", formatTime(269_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }

    @Test
    fun sourceErrorsMapToPlainReasons() {
        assertEquals(PlaybackErrorReason.Timeout, playbackErrorReason(SourceException("t", code = "TIMEOUT")))
        assertEquals(PlaybackErrorReason.Network, playbackErrorReason(SourceException("n", code = "NETWORK")))
        assertEquals(
            PlaybackErrorReason.Unavailable,
            playbackErrorReason(SourceException("l", code = "INVALID_LEVEL")),
        )
        assertEquals(PlaybackErrorReason.Unknown, playbackErrorReason(IllegalStateException("x")))
    }

    @Test
    fun pullToExpandNeedsDistanceOrUpwardFling() {
        // Slow drags: pass a quarter of the travel.
        assertTrue(shouldExpandFromPull(0.26f, 0f))
        assertFalse(shouldExpandFromPull(0.20f, 0f))
        // Fast flings win regardless of distance.
        assertTrue(shouldExpandFromPull(0.05f, -1_200f))
        assertFalse(shouldExpandFromPull(0.90f, 1_200f))
        // Just below the fling threshold the distance decides.
        assertFalse(shouldExpandFromPull(0.10f, -600f))
        assertTrue(shouldExpandFromPull(0.40f, -600f))
    }

    @Test
    fun lyricsIndexFollowsPlaybackPosition() {
        val lines = listOf(
            LyricLine(1_000L, "a"),
            LyricLine(5_000L, "b"),
            LyricLine(9_000L, "c"),
        )
        assertEquals(-1, lyricsIndexAt(lines, 0L))
        assertEquals(0, lyricsIndexAt(lines, 1_000L))
        assertEquals(0, lyricsIndexAt(lines, 4_999L))
        assertEquals(1, lyricsIndexAt(lines, 5_000L))
        assertEquals(2, lyricsIndexAt(lines, 60_000L))
        assertEquals(-1, lyricsIndexAt(emptyList(), 1_000L))
    }

    @Test
    fun capsuleSwipeCommitsPastFixedThreshold() {
        // Swipe left = next, swipe right = previous.
        assertEquals(1, capsuleSwipeDirection(-300f, 300f, hasNext = true, hasPrevious = true))
        assertEquals(-1, capsuleSwipeDirection(300f, 300f, hasNext = true, hasPrevious = true))
        // Below the threshold nothing happens.
        assertEquals(0, capsuleSwipeDirection(-299f, 300f, hasNext = true, hasPrevious = true))
        assertEquals(0, capsuleSwipeDirection(299f, 300f, hasNext = true, hasPrevious = true))
        // Blocked at the ends of the queue.
        assertEquals(0, capsuleSwipeDirection(-400f, 300f, hasNext = false, hasPrevious = true))
        assertEquals(0, capsuleSwipeDirection(400f, 300f, hasNext = true, hasPrevious = false))
    }

    @Test
    fun preferredQualityStartsThereAndOnlyStepsDown() {
        assertEquals(defaultPlayLevels("kw"), playLevelsFor("kw", null))
        assertEquals(defaultPlayLevels("kw"), playLevelsFor("kw", "  "))
        assertEquals(
            listOf("lossless", "exhigh", "standard"),
            playLevelsFor("kw", "lossless"),
        )
        assertEquals(
            listOf("master", "atmos_plus", "atmos", "lossless", "exhigh", "standard"),
            playLevelsFor("kw", "master"),
        )
        assertEquals(listOf("standard"), playLevelsFor("kw", "standard"))
        // A level from another platform is mapped to the closest one this platform lists.
        assertEquals(
            listOf("jymaster", "sur", "lossless", "exhigh", "standard"),
            playLevelsFor("tx", "master"),
        )
    }

    @Test
    fun defaultPlaybackQualityOptionsStartWithAutoThenHighestFirst() {
        assertEquals("", PlaybackQualityOptions.first())
        assertEquals(LevelPolicy.BATCH_LEVELS.reversed(), PlaybackQualityOptions.drop(1))
        assertEquals(0, playbackQualityIndex(""))
        assertEquals(0, playbackQualityIndex("unknown"))
        assertEquals(1, playbackQualityIndex("master"))
        assertEquals(PlaybackQualityOptions.lastIndex, playbackQualityIndex("standard"))
    }

    @Test
    fun coverAccentSamplesLargeCoversDownToThumbnail() {
        // A 1000px cover used to be decoded in full (~4 MB) before shrinking to 24x24.
        val sample = CoverColors.accentSampleSize(1000, 1000)
        assertEquals(16, sample)
        assertTrue(sample > 1)
        // Sampling is power-of-two, so the decoded edge lands in [target, 2*target).
        val edge = 1000 / sample
        assertTrue(edge >= 48)
        assertTrue(edge < 96)
    }

    @Test
    fun coverAccentLeavesSmallCoversUntouched() {
        assertEquals(1, CoverColors.accentSampleSize(24, 24))
        assertEquals(1, CoverColors.accentSampleSize(0, 0))
        assertEquals(1, CoverColors.accentSampleSize(40, 40))
    }

    @Test
    fun coverAccentUsesLongestEdgeAndPowerOfTwo() {
        // Portrait cover: the long edge drives sampling so the short edge stays drawable.
        val sample = CoverColors.accentSampleSize(400, 1200)
        assertEquals(16, sample)
        assertTrue((sample and (sample - 1)) == 0) // power of two
    }
}
