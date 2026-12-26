package com.mutesee.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundPlanTest {
    @Test
    fun largePhotoSamplesBeforeBlurAndKeepsOutputGeometry() {
        assertEquals(BackgroundPlan(4, 1000, 750, 12), backgroundPlan(4000, 3000, 1))
        assertEquals(BackgroundPlan(4, 666, 500, 20), backgroundPlan(4000, 3000, 2))
        assertEquals(BackgroundPlan(8, 500, 375, 30), backgroundPlan(4000, 3000, 3))
    }

    @Test
    fun clearPhoneBackgroundStaysFullSize() {
        assertEquals(BackgroundPlan(1, 1440, 3200, 0), backgroundPlan(1440, 3200, 0))
    }

    @Test
    fun oddDimensionsAndTinyImagesStayDrawable() {
        assertEquals(BackgroundPlan(4, 180, 400, 5), backgroundPlan(1081, 2401, 2))
        assertEquals(BackgroundPlan(1, 1, 1, 1), backgroundPlan(1, 1, 3))
    }

    @Test
    fun largeBackgroundKeepsOriginalGeometry() {
        assertEquals(BackgroundPlan(1, 4000, 3000, 0), backgroundPlan(4000, 3000, 0))
        assertEquals(BackgroundPlan(4, 1500, 1000, 18), backgroundPlan(6000, 4000, 1))
    }
}
