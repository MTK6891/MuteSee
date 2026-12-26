package com.zeroui.kit.components

import org.junit.Assert.assertEquals
import org.junit.Test

class CardSurfaceTest {
    @Test
    fun defaultTransparencyKeepsTheCardSliceAlpha() {
        assertEquals(0.90f, cardSurfaceAlpha(DefaultCardTransparency), 0.001f)
    }

    @Test
    fun transparencyRangeIsClampedAndMonotonic() {
        assertEquals(1.00f, cardSurfaceAlpha(-20), 0.001f)
        assertEquals(1.00f, cardSurfaceAlpha(0), 0.001f)
        assertEquals(0.50f, cardSurfaceAlpha(100), 0.001f)
        assertEquals(0.50f, cardSurfaceAlpha(180), 0.001f)
        assertEquals(true, cardSurfaceAlpha(60) < cardSurfaceAlpha(20))
    }
}
