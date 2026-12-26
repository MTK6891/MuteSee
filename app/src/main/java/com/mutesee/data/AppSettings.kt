package com.mutesee.data

import androidx.compose.runtime.Immutable
import com.zeroui.kit.components.SettingIconStyle
import com.zeroui.kit.navigation.PredictiveBackMode
import com.zeroui.kit.theme.ColorSpecMode
import com.zeroui.kit.theme.DarkMode
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.MotionMode
import com.zeroui.kit.theme.ThemeSettings
import com.zeroui.kit.theme.UiStyle
import com.mutesee.feature.settings.AppearanceExtras
import com.mutesee.feature.settings.KeyColorFromBackground
import com.mutesee.feature.settings.ThemeMode
import kotlinx.serialization.Serializable
import com.zeroui.kit.theme.PaletteStyle

/** Persisted user settings. */
@Immutable
@Serializable
data class AppSettings(
    val welcomeCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.System,
    val uiStyle: UiStyle = UiStyle.Miuix,
    val monet: Boolean = false,
    val monetKeyColor: Int = 0,
    val monetPaletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    val colorSpec: ColorSpecMode = ColorSpecMode.Auto,
    val pureBlack: Boolean = false,
    val reduceMotion: MotionMode = MotionMode.System,
    val glassMode: GlassMode = GlassMode.Liquid,
    val glassIntensity: Int = 100,
    val blurIntensity: Int = 45,
    val glassTransparency: Int = 70,
    /** Transparency of translucent card surfaces (higher = see-through); 20 matches Card Slice. */
    val cardTransparency: Int = 20,
    val predictiveBack: PredictiveBackMode = PredictiveBackMode.Custom,
    val iconStyle: SettingIconStyle = SettingIconStyle.Filled,
    val homeBackground: String = "",
    val homeBackgroundDim: Int = 40,
    val extras: AppearanceExtras = AppearanceExtras(topBarBlur = true),
    val language: Int = 0,
    val crashLog: Boolean = true,
    val autoCheckUpdate: Boolean = false,
    val lastUpdateCheck: Long = 0L,
    val bottomBarLabels: Boolean = true,
    val cacheLimitMb: Int = 512,
    val embedLyrics: Boolean = true,
    val saveLyricFile: Boolean = false,
    val lyricsWithTranslation: Boolean = true,
    val embedCover: Boolean = true,
    val saveCoverFile: Boolean = false,
    val overwriteExisting: Boolean = true,
    val namingPreset: String = "title_artist",
    val downloadFolderUri: String = "",
    val autoDowngrade: Boolean = true,
    /** Keeps the resolved audio URL on a download task so it can be copied later. */
    val saveDirectUrl: Boolean = true,
    /** Preferred quality for the download-check sheet; blank means auto (highest available). */
    val searchQuality: String = "",
    /** Default playback quality level; blank means the platform's automatic chain. */
    val playbackQuality: String = "",
    /** Lyric format to download: "plain" (line-synced LRC) or "verbatim" (word-by-word). */
    val lyricFormat: String = "plain",
    /** Cover art resolution to fetch: "500", "800", "1200" or "original". */
    val coverQuality: String = "800",
    /** Whether to enrich audio tags with extra metadata (date, track/disc, composer, etc.). */
    val enrichTags: Boolean = true,
    val navOrder: String = "",
    val navHidden: String = "",
    val homeOrder: String = "",
    val homeHidden: String = "",
)

/** Returns a copy with default appearance values and every other field unchanged. */
fun AppSettings.withDefaultAppearance(): AppSettings {
    val defaults = AppSettings()
    return copy(
        themeMode = defaults.themeMode,
        uiStyle = defaults.uiStyle,
        monet = defaults.monet,
        monetKeyColor = defaults.monetKeyColor,
        monetPaletteStyle = defaults.monetPaletteStyle,
        colorSpec = defaults.colorSpec,
        pureBlack = defaults.pureBlack,
        reduceMotion = defaults.reduceMotion,
        glassMode = defaults.glassMode,
        glassIntensity = defaults.glassIntensity,
        blurIntensity = defaults.blurIntensity,
        glassTransparency = defaults.glassTransparency,
        cardTransparency = defaults.cardTransparency,
        predictiveBack = defaults.predictiveBack,
        iconStyle = defaults.iconStyle,
        homeBackground = defaults.homeBackground,
        homeBackgroundDim = defaults.homeBackgroundDim,
        extras = defaults.extras,
    )
}

/** Maps the settings to the theme input. */
fun AppSettings.toThemeSettings(backgroundSeed: Int): ThemeSettings = ThemeSettings(
    style = uiStyle,
    darkMode = when (themeMode) {
        ThemeMode.System -> DarkMode.System
        ThemeMode.Light -> DarkMode.Light
        ThemeMode.Dark -> DarkMode.Dark
    },
    dynamicColor = monet,
    seedColor = if (monetKeyColor == KeyColorFromBackground) backgroundSeed else monetKeyColor,
    palette = monetPaletteStyle,
    colorSpec = colorSpec,
    pureBlack = pureBlack,
    motion = reduceMotion,
    uiScale = extras.uiScale,
    glassMode = glassMode,
    glassIntensity = glassIntensity,
    blurIntensity = blurIntensity,
    glassTransparency = glassTransparency,
    cardTransparency = cardTransparency,
    listDensity = extras.listDensity,
    topBar = extras.topBar,
    topBarBlur = extras.topBarBlur,
    smoothCorners = extras.smoothCorners,
    elasticScroll = extras.elasticScroll,
    haptics = extras.haptics,
    dialogPosition = extras.dialogPosition,
    iconStyle = iconStyle,
    predictiveBack = predictiveBack,
)
