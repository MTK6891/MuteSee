package com.mutesee.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.zeroui.kit.components.SettingIconStyle
import com.zeroui.kit.navigation.PredictiveBackMode
import com.zeroui.kit.theme.ColorSpecMode
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.MotionMode
import com.zeroui.kit.theme.UiStyle
import com.mutesee.data.AppSettings
import com.mutesee.data.AppearanceCode
import com.zeroui.kit.theme.PaletteStyle

/** Read and write access to [AppSettings] for the settings pages. */
@Stable
class AppController(
    private val settingsState: State<AppSettings>,
    private val backgroundSeedState: IntState,
    private val update: ((AppSettings) -> AppSettings) -> Unit,
    private val reset: () -> Unit,
) {
    val settings: AppSettings get() = settingsState.value
    val backgroundSeed: Int get() = backgroundSeedState.intValue

    val themeMode: ThemeMode get() = settings.themeMode
    val glassMode: GlassMode get() = settings.glassMode
    val glassIntensity: Int get() = settings.glassIntensity
    val blurIntensity: Int get() = settings.blurIntensity
    val glassTransparency: Int get() = settings.glassTransparency
    val cardTransparency: Int get() = settings.cardTransparency
    val predictiveBackMode: PredictiveBackMode get() = settings.predictiveBack
    val iconStyle: SettingIconStyle get() = settings.iconStyle
    val monet: Boolean get() = settings.monet
    val monetKeyColor: Int get() = settings.monetKeyColor
    val monetPaletteStyle: PaletteStyle get() = settings.monetPaletteStyle
    val colorSpec: ColorSpecMode get() = settings.colorSpec
    val uiStyle: UiStyle get() = settings.uiStyle
    val homeBackground: String get() = settings.homeBackground
    val homeBackgroundDim: Int get() = settings.homeBackgroundDim
    val bottomBarLabels: Boolean get() = settings.bottomBarLabels
    val cacheLimitMb: Int get() = settings.cacheLimitMb
    val autoDowngrade: Boolean get() = settings.autoDowngrade
    val saveDirectUrl: Boolean get() = settings.saveDirectUrl
    val searchQuality: String get() = settings.searchQuality
    val playbackQuality: String get() = settings.playbackQuality
    val embedLyrics: Boolean get() = settings.embedLyrics
    val saveLyricFile: Boolean get() = settings.saveLyricFile
    val lyricsWithTranslation: Boolean get() = settings.lyricsWithTranslation
    val embedCover: Boolean get() = settings.embedCover
    val saveCoverFile: Boolean get() = settings.saveCoverFile
    val lyricFormat: String get() = settings.lyricFormat
    val coverQuality: String get() = settings.coverQuality
    val enrichTags: Boolean get() = settings.enrichTags
    val overwriteExisting: Boolean get() = settings.overwriteExisting
    val namingPreset: String get() = settings.namingPreset
    val downloadFolderUri: String get() = settings.downloadFolderUri
    val pureBlack: Boolean get() = settings.pureBlack
    val reduceMotionMode: MotionMode get() = settings.reduceMotion
    val extras: AppearanceExtras get() = settings.extras

    fun setThemeMode(value: ThemeMode) = update { it.copy(themeMode = value) }
    fun setGlassMode(value: GlassMode) = update { it.copy(glassMode = value) }
    fun setGlassIntensity(value: Int) = update { it.copy(glassIntensity = value) }
    fun setBlurIntensity(value: Int) = update { it.copy(blurIntensity = value) }
    fun setGlassTransparency(value: Int) = update { it.copy(glassTransparency = value.coerceIn(0, 100)) }
    fun setCardTransparency(value: Int) = update { it.copy(cardTransparency = value.coerceIn(0, 100)) }
    fun setPredictiveBackMode(value: PredictiveBackMode) = update { it.copy(predictiveBack = value) }
    fun setIconStyle(value: SettingIconStyle) = update { it.copy(iconStyle = value) }
    fun setMonet(value: Boolean) = update { it.copy(monet = value) }
    fun setMonetKeyColor(value: Int) = update { it.copy(monetKeyColor = value) }
    fun setMonetPaletteStyle(value: PaletteStyle) = update { it.copy(monetPaletteStyle = value) }
    fun setColorSpec(value: ColorSpecMode) = update { it.copy(colorSpec = value) }
    fun setUiStyle(value: UiStyle) = update { it.copy(uiStyle = value) }
    fun setHomeBackground(value: String) = update { it.copy(homeBackground = value) }
    fun setHomeBackgroundDim(value: Int) = update { it.copy(homeBackgroundDim = value) }
    fun setPureBlack(value: Boolean) = update { it.copy(pureBlack = value) }
    fun setReduceMotionMode(value: MotionMode) = update { it.copy(reduceMotion = value) }
    fun setExtras(value: AppearanceExtras) = update { it.copy(extras = value) }
    fun setLanguage(value: Int) = update { it.copy(language = value) }
    fun setCrashLog(value: Boolean) = update { it.copy(crashLog = value) }
    fun setAutoCheckUpdate(value: Boolean) = update { it.copy(autoCheckUpdate = value) }
    fun setLastUpdateCheck(value: Long) = update { it.copy(lastUpdateCheck = value) }
    fun setBottomBarLabels(value: Boolean) = update { it.copy(bottomBarLabels = value) }
    fun setCacheLimitMb(value: Int) = update { it.copy(cacheLimitMb = value) }
    fun setAutoDowngrade(value: Boolean) = update { it.copy(autoDowngrade = value) }
    fun setSaveDirectUrl(value: Boolean) = update { it.copy(saveDirectUrl = value) }
    fun setSearchQuality(value: String) = update { it.copy(searchQuality = value) }
    fun setPlaybackQuality(value: String) = update { it.copy(playbackQuality = value) }
    fun setEmbedLyrics(value: Boolean) = update { it.copy(embedLyrics = value) }
    fun setSaveLyricFile(value: Boolean) = update { it.copy(saveLyricFile = value) }
    fun setLyricsWithTranslation(value: Boolean) = update { it.copy(lyricsWithTranslation = value) }
    fun setEmbedCover(value: Boolean) = update { it.copy(embedCover = value) }
    fun setSaveCoverFile(value: Boolean) = update { it.copy(saveCoverFile = value) }
    fun setLyricFormat(value: String) = update { it.copy(lyricFormat = value) }
    fun setCoverQuality(value: String) = update { it.copy(coverQuality = value) }
    fun setEnrichTags(value: Boolean) = update { it.copy(enrichTags = value) }
    fun setOverwriteExisting(value: Boolean) = update { it.copy(overwriteExisting = value) }
    fun setNamingPreset(value: String) = update { it.copy(namingPreset = value) }
    fun setDownloadFolderUri(value: String) = update { it.copy(downloadFolderUri = value) }
    fun setNavLayout(order: String, hidden: String) = update { it.copy(navOrder = order, navHidden = hidden) }
    fun setHomeLayout(order: String, hidden: String) = update { it.copy(homeOrder = order, homeHidden = hidden) }
    fun replayWelcome() = update { it.copy(welcomeCompleted = false) }

    /** Restores the default appearance. */
    fun resetAppearance() = reset()

    /** Applies the appearance code in [text]; returns false when there is none. */
    fun importAppearance(text: String): Boolean {
        val next = AppearanceCode.apply(settings, text) ?: return false
        update { next }
        return true
    }
}

/** Reads one value from the settings; the caller recomposes when that value changes. */
@Composable
fun <T> AppController.observe(selector: (AppSettings) -> T): T =
    remember(this) { derivedStateOf { selector(settings) } }.value

/** Settings access for the current composition. */
val LocalAppController = staticCompositionLocalOf<AppController> {
    error("AppController is not provided")
}
