package com.mutesee.data

import com.zeroui.kit.theme.GlassMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceDefaultsTest {
    @Test
    fun newInstallUsesLiquidGlassWithBlurAndTopBarBlur() {
        val defaults = AppSettings()
        assertEquals(GlassMode.Liquid, defaults.glassMode)
        assertEquals(100, defaults.glassIntensity)
        assertEquals(70, defaults.glassTransparency)
        assertEquals(20, defaults.cardTransparency)
        assertEquals(45, defaults.blurIntensity)
        assertTrue(defaults.extras.topBarBlur)
        assertEquals("", defaults.searchQuality)
    }

    @Test
    fun restoringDefaultAppearanceReturnsToTheNewDefaults() {
        val reset = AppSettings(
            glassMode = GlassMode.Off,
            glassIntensity = 150,
            glassTransparency = 30,
            cardTransparency = 80,
            blurIntensity = 120,
            extras = AppearanceDefaultsTest_extras(topBarBlur = false),
        ).withDefaultAppearance()
        val defaults = AppSettings()
        assertEquals(GlassMode.Liquid, reset.glassMode)
        assertEquals(100, reset.glassIntensity)
        assertEquals(70, reset.glassTransparency)
        assertEquals(20, reset.cardTransparency)
        assertEquals(45, reset.blurIntensity)
        assertTrue(reset.extras.topBarBlur)
    }

    private fun AppearanceDefaultsTest_extras(topBarBlur: Boolean) =
        com.mutesee.feature.settings.AppearanceExtras(topBarBlur = topBarBlur)
}
