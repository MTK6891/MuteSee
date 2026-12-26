package com.mutesee.data

import com.zeroui.kit.navigation.PageTransition
import com.zeroui.kit.navigation.PredictiveBackMode
import com.zeroui.kit.theme.ColorSpecMode
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.MotionMode
import com.zeroui.kit.theme.UiStyle
import com.mutesee.feature.settings.AppearanceExtras
import com.mutesee.feature.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.zeroui.kit.theme.PaletteStyle
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class SettingsCodecTest {
    private val sample = AppSettings(
        welcomeCompleted = true,
        themeMode = ThemeMode.Dark,
        uiStyle = UiStyle.Material,
        monet = true,
        monetKeyColor = 0xFF00A87E.toInt(),
        monetPaletteStyle = PaletteStyle.Vibrant,
        colorSpec = ColorSpecMode.Spec2025,
        pureBlack = true,
        reduceMotion = MotionMode.Reduced,
        glassMode = GlassMode.Liquid,
        glassIntensity = 150,
        blurIntensity = 160,
        glassTransparency = 72,
        cardTransparency = 36,
        predictiveBack = PredictiveBackMode.Off,
        extras = AppearanceExtras(uiScale = 90, pageTransition = PageTransition.SlideFade),
    )

    @Test
    fun encodedSettingsDecodeToTheSameValue() {
        assertEquals(sample, SettingsCodec.decode(SettingsCodec.encode(sample)))
    }

    @Test
    fun missingOrMalformedInputUsesDefaults() {
        assertEquals(AppSettings(), SettingsCodec.decode(null))
        assertEquals(AppSettings(), SettingsCodec.decode("not json"))
        assertEquals(AppSettings(), SettingsCodec.decode("[1, 2]"))
    }

    @Test
    fun unknownValuesFallBackPerField() {
        val decoded = SettingsCodec.decode("""{"welcomeCompleted":true,"uiStyle":"Removed","unknownKey":1}""")

        assertTrue(decoded.welcomeCompleted)
        assertEquals(UiStyle.Miuix, decoded.uiStyle)
    }

    @Test
    fun defaultAppearanceKeepsOtherFields() {
        val reset = sample.copy(language = 2).withDefaultAppearance()

        assertTrue(reset.welcomeCompleted)
        assertEquals(2, reset.language)
        assertEquals(AppSettings().uiStyle, reset.uiStyle)
        assertEquals(AppSettings().colorSpec, reset.colorSpec)
        assertEquals(AppSettings().glassIntensity, reset.glassIntensity)
        assertEquals(AppSettings().blurIntensity, reset.blurIntensity)
        assertEquals(AppSettings().glassTransparency, reset.glassTransparency)
        assertEquals(AppSettings().cardTransparency, reset.cardTransparency)
        assertEquals(AppSettings().extras, reset.extras)
    }

    @Test
    fun appearanceCodeCarriesAndRestoresBlurIntensity() {
        val code = AppearanceCode.export(sample.copy(blurIntensity = 175))

        val applied = AppearanceCode.apply(AppSettings(), code)

        assertEquals(175, applied?.blurIntensity)
        assertEquals(sample.glassIntensity, applied?.glassIntensity)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun oldAppearanceCodeWithoutBlurIntensityUsesDefault() {
        val encoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val exported = AppearanceCode.export(sample)
        val raw = String(encoder.decode(exported.removePrefix("ZUI1-")))
        val legacy = raw.replace(",\"blurIntensity\":160", "")
        val oldCode = "ZUI1-" + encoder.encode(legacy.toByteArray())

        val applied = AppearanceCode.apply(AppSettings(), oldCode)

        assertNotNull(applied)
        assertEquals(sample.glassIntensity, applied?.glassIntensity)
        assertEquals(45, applied?.blurIntensity)
    }

    @Test
    fun appearanceCodeCarriesAndRestoresGlassTransparency() {
        val code = AppearanceCode.export(sample.copy(glassTransparency = 35))

        val applied = AppearanceCode.apply(AppSettings(), code)

        assertEquals(35, applied?.glassTransparency)
        assertEquals(70, AppSettings().glassTransparency)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun oldAppearanceCodeWithoutGlassTransparencyUsesDefault() {
        val encoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val exported = AppearanceCode.export(sample)
        val raw = String(encoder.decode(exported.removePrefix("ZUI1-")))
        val legacy = raw.replace(",\"glassTransparency\":72", "")
        val oldCode = "ZUI1-" + encoder.encode(legacy.toByteArray())

        val applied = AppearanceCode.apply(AppSettings(), oldCode)

        assertNotNull(applied)
        assertEquals(70, applied?.glassTransparency)
        assertEquals(160, applied?.blurIntensity)
    }

    @Test
    fun appearanceCodeCarriesAndRestoresCardTransparency() {
        val code = AppearanceCode.export(sample.copy(cardTransparency = 55))

        val applied = AppearanceCode.apply(AppSettings(), code)

        assertEquals(55, applied?.cardTransparency)
        assertEquals(20, AppSettings().cardTransparency)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun oldAppearanceCodeWithoutCardTransparencyUsesDefault() {
        val encoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val exported = AppearanceCode.export(sample)
        val raw = String(encoder.decode(exported.removePrefix("ZUI1-")))
        val legacy = raw.replace(",\"cardTransparency\":36", "")
        val oldCode = "ZUI1-" + encoder.encode(legacy.toByteArray())

        val applied = AppearanceCode.apply(AppSettings(), oldCode)

        assertNotNull(applied)
        assertEquals(20, applied?.cardTransparency)
        assertEquals(72, applied?.glassTransparency)
    }

    @Test
    fun appearanceCodeDetectsAndRejectsText() {
        assertTrue(AppearanceCode.looksLike("Try ZUI1-abc_d"))
        assertNull(AppearanceCode.apply(AppSettings(), "no code here"))
        assertNotNull(AppearanceCode)
    }

    @Test
    fun legacyFrostedGlassModeFallsBackToLiquid() {
        val decoded = SettingsCodec.decode("""{"glassMode":"Frosted"}""")
        assertEquals(GlassMode.Liquid, decoded.glassMode)
    }

    @Test
    fun encodedTextCarriesTheCurrentVersion() {
        assertTrue(SettingsCodec.encode(sample).contains("\"schemaVersion\":${SettingsCodec.CurrentVersion}"))
    }

    @Test
    fun unversionedTextIsMigratedAndDecoded() {
        val decoded = SettingsCodec.decode("""{"welcomeCompleted":true,"glassIntensity":120}""")

        assertTrue(decoded.welcomeCompleted)
        assertEquals(120, decoded.glassIntensity)
        assertEquals(45, decoded.blurIntensity)
    }

    @Test
    fun newerVersionIsDecodedWithoutReset() {
        val decoded = SettingsCodec.decode("""{"schemaVersion":99,"welcomeCompleted":true}""")

        assertTrue(decoded.welcomeCompleted)
    }

    @Test
    fun undecodableTextIsReportedOnce() {
        val reported = mutableListOf<String>()

        val decoded = SettingsCodec.decode("{broken") { raw, _ -> reported += raw }

        assertEquals(AppSettings(), decoded)
        assertEquals(listOf("{broken"), reported)
    }

    @Test
    fun blankTextIsNotReported() {
        var reported = false

        SettingsCodec.decode("  ") { _, _ -> reported = true }
        SettingsCodec.decode(null) { _, _ -> reported = true }

        assertFalse(reported)
    }
}
