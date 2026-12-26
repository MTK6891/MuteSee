package com.zeroui.kit.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurIntensityTest {
    @Test
    fun defaultMapsToTheDesignedFullBlur() {
        assertEquals(1f, blurIntensityFactor(DefaultBlurIntensity), 0.001f)
    }

    @Test
    fun zeroIsCrispAndUpperBoundDoublesBlur() {
        assertEquals(0f, blurIntensityFactor(0), 0.001f)
        assertEquals(2f, blurIntensityFactor(200), 0.001f)
        assertEquals(2f, blurIntensityFactor(320), 0.001f)
    }

    @Test
    fun mappingIsMonotonic() {
        var previous = blurIntensityFactor(0)
        for (percent in 5..200 step 5) {
            val current = blurIntensityFactor(percent)
            assertTrue(current >= previous)
            previous = current
        }
    }
}
