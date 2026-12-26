package com.mutesee.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {
    private fun mb(value: Long): Long = value * 1024L * 1024L

    @Test
    fun optionsAreSortedAndContainDefault() {
        assertEquals(CacheLimitOptionsMb.sorted(), CacheLimitOptionsMb)
        assertTrue(DefaultCacheLimitMb in CacheLimitOptionsMb)
    }

    @Test
    fun limitIndexFallsBackToClosestOption() {
        assertEquals(0, cacheLimitIndex(128))
        assertEquals(2, cacheLimitIndex(512))
        assertEquals(4, cacheLimitIndex(2048))
        assertEquals(0, cacheLimitIndex(64))
        assertEquals(2, cacheLimitIndex(768))
        assertEquals(4, cacheLimitIndex(9999))
    }

    @Test
    fun sizeFormattingUsesReadableUnits() {
        assertEquals("0.0 MB", formatCacheSize(0))
        assertEquals("12.5 MB", formatCacheSize((12.5 * 1024 * 1024).toLong()))
        assertEquals("128 MB", formatCacheSize(mb(128)))
        assertEquals("512 MB", formatCacheSize(mb(512)))
        assertEquals("1 GB", formatCacheSize(mb(1024)))
        assertEquals("2 GB", formatCacheSize(mb(2048)))
        assertEquals("1.5 GB", formatCacheSize(mb(1536)))
    }
}
