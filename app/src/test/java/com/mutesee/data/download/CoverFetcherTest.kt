package com.mutesee.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverFetcherTest {
    private val fetcher = CoverFetcher()

    @Test
    fun originalQualityNeverSamples() {
        // "original" maps to edge=0; the full cover must be decoded untouched.
        assertEquals(1, fetcher.decodeSampleSize(4000, 3000, 0))
        assertEquals(1, fetcher.decodeSampleSize(4000, 3000, -1))
    }

    @Test
    fun largeCoverIsSampledTowardTwiceTargetEdge() {
        // 800px quality: decode at ~1600px instead of the full 4000px, then scale to 800.
        val sample = fetcher.decodeSampleSize(4000, 3000, 800)
        assertEquals(2, sample)
        val decodedLongEdge = 4000 / sample
        assertTrueInRange(decodedLongEdge, 1600, 3200)
    }

    @Test
    fun smallCoverIsNotSampled() {
        // A cover already at/below 2x target decodes at full size; scale is a no-op.
        assertEquals(1, fetcher.decodeSampleSize(300, 300, 800))
        assertEquals(1, fetcher.decodeSampleSize(1200, 900, 800))
    }

    @Test
    fun sampleIsAlwaysPowerOfTwo() {
        for (edge in listOf(500, 800, 1200)) {
            for ((w, h) in listOf(4000 to 3000, 1920 to 1080, 8000 to 8000)) {
                val s = fetcher.decodeSampleSize(w, h, edge)
                assertEquals(0, s and (s - 1)) // power of two
            }
        }
    }

    private fun assertTrueInRange(value: Int, lo: Int, hiExclusive: Int) {
        assert(value >= lo) { "$value >= $lo" }
        assert(value < hiExclusive) { "$value < $hiExclusive" }
    }
}
