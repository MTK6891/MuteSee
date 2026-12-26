package com.mutesee.feature.settings

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.cardSurfaceAlpha
import com.zeroui.kit.components.DropdownPreference
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.PreferenceIcon
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SettingIcons
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.Text
import com.zeroui.kit.effect.BgEffectBackground
import com.zeroui.kit.glass.LiquidSlider
import com.zeroui.kit.glass.blurIntensityFactor
import com.zeroui.kit.glass.blurSource
import com.zeroui.kit.glass.glassSurfaceAlpha
import com.zeroui.kit.glass.hyperGlass
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberBlurBackdrop
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.mutesee.BuildConfig
import com.mutesee.R
import com.mutesee.data.CrashLogger
import com.mutesee.data.LauncherIcon
import com.mutesee.feature.update.openDownload
import com.mutesee.core.vector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.icon.MiuixIcons
import com.zeroui.kit.theme.ZeroTheme
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.squircle.squircleSurface
import kotlin.math.roundToInt

private val GlassIntensityRange = 0.25f..2f

private val BlurIntensityRange = 0f..2f

private val GlassTransparencyRange = 0f..1f

private enum class GlassTuningKind { Intensity, Blur, Transparency, CardTransparency }

private val RowCardModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

/** Application settings list. */
@Composable
fun AppSettingsPage(
    pad: PaddingValues,
    onTheme: () -> Unit,
    onAbout: () -> Unit,
    onRuntimeLog: () -> Unit,
) {
    val context = LocalContext.current
    val controller = LocalAppController.current
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = pad) {
        item { SectionTitle(stringResource(R.string.appearance)) }
        item {
            ListCard(RowCardModifier) {
                ArrowPreference(
                    title = stringResource(R.string.theme_settings),
                    startAction = { PreferenceIcon(SettingIcons.theme) },
                    summary = stringResource(R.string.theme_settings_sub),
                    onClick = onTheme,
                )
            }
        }

        item { SectionTitle(stringResource(R.string.language)) }
        item {
            ListCard(RowCardModifier) {
                DropdownPreference(
                    title = stringResource(R.string.language),
                    startAction = { PreferenceIcon(SettingIcons.translate) },
                    summary = stringResource(R.string.language_sub),
                    items = listOf(
                        stringResource(R.string.lang_system),
                        stringResource(R.string.lang_zh),
                        stringResource(R.string.lang_en),
                        stringResource(R.string.lang_ru),
                    ),
                    selectedIndex = controller.settings.language.coerceIn(0, 3),
                    onSelectedIndexChange = { index ->
                        if (index != controller.settings.language) {
                            controller.setLanguage(index)
                            (context as? Activity)?.recreate()
                        }
                    },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.download_section)) }
        item { DownloadSettingsCard(RowCardModifier) }

        item { SectionTitle(stringResource(R.string.log_section)) }
        item {
            ListCard(RowCardModifier) {
                SwitchPreference(
                    title = stringResource(R.string.app_log),
                    startAction = { PreferenceIcon(SettingIcons.appLog) },
                    summary = stringResource(R.string.app_log_sub),
                    checked = controller.settings.crashLog,
                    onCheckedChange = {
                        controller.setCrashLog(it)
                        CrashLogger.setEnabled(it)
                    },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.privacy_section)) }
        item {
            var iconVisible by remember { mutableStateOf(LauncherIcon.isVisible(context)) }
            var showHideConfirm by remember { mutableStateOf(false) }
            ListCard(RowCardModifier) {
                SwitchPreference(
                    title = stringResource(R.string.hide_launcher_icon),
                    startAction = { PreferenceIcon(SettingIcons.hideLauncher) },
                    summary = stringResource(R.string.hide_launcher_icon_sub),
                    checked = !iconVisible,
                    onCheckedChange = { hide ->
                        if (hide) {
                            showHideConfirm = true
                        } else {
                            iconVisible = true
                            LauncherIcon.setVisible(context, true)
                        }
                    },
                )
            }
            if (showHideConfirm) {
                ConfirmDialog(
                    title = stringResource(R.string.hide_launcher_icon),
                    message = stringResource(R.string.hide_launcher_icon_confirm_msg),
                    confirmText = stringResource(R.string.hide_launcher_icon_do),
                    onDismiss = { showHideConfirm = false },
                    onConfirm = {
                        showHideConfirm = false
                        iconVisible = false
                        LauncherIcon.setVisible(context, false)
                    },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.others)) }
        item {
            ListCard(RowCardModifier) {
                ArrowPreference(
                    title = stringResource(R.string.runtime_log_title),
                    startAction = { PreferenceIcon(SettingIcons.appLog) },
                    summary = stringResource(R.string.runtime_log_entry_sub),
                    onClick = onRuntimeLog,
                )
                ArrowPreference(
                    title = stringResource(R.string.about),
                    startAction = { PreferenceIcon(SettingIcons.about) },
                    summary = stringResource(R.string.about_sub),
                    onClick = onAbout,
                )
            }
        }
    }
}

/** Liquid Glass refraction strength page with a live preview. */
@Composable
fun GlassIntensityPage(pad: PaddingValues) = GlassTuningPage(pad, GlassTuningKind.Intensity)

/** Background blur strength page with a live preview. */
@Composable
fun BlurIntensityPage(pad: PaddingValues) = GlassTuningPage(pad, GlassTuningKind.Blur)

/** Liquid Glass capsule transparency page with a live preview. */
@Composable
fun GlassTransparencyPage(pad: PaddingValues) = GlassTuningPage(pad, GlassTuningKind.Transparency)

/** Translucent card surface transparency page with a live preview. */
@Composable
fun CardTransparencyPage(pad: PaddingValues) = GlassTuningPage(pad, GlassTuningKind.CardTransparency)

@Composable
private fun GlassTuningPage(pad: PaddingValues, kind: GlassTuningKind) {
    val controller = LocalAppController.current
    var draftGlass by remember(controller.glassIntensity) { mutableIntStateOf(controller.glassIntensity) }
    var draftBlur by remember(controller.blurIntensity) { mutableIntStateOf(controller.blurIntensity) }
    var draftTransparency by remember(controller.glassTransparency) {
        mutableIntStateOf(controller.glassTransparency)
    }
    var draftCardTransparency by remember(controller.cardTransparency) {
        mutableIntStateOf(controller.cardTransparency)
    }
    val glassState = rememberUpdatedState(draftGlass)
    val blurState = rememberUpdatedState(draftBlur)
    val transparencyState = rememberUpdatedState(draftTransparency)
    val cardTransparencyState = rememberUpdatedState(draftCardTransparency)
    val sliderValue = remember(kind) {
        {
            when (kind) {
                GlassTuningKind.Intensity -> glassState.value / 100f
                GlassTuningKind.Blur -> blurState.value / 100f
                GlassTuningKind.Transparency -> transparencyState.value / 100f
                GlassTuningKind.CardTransparency -> cardTransparencyState.value / 100f
            }
        }
    }
    val intensity = draftGlass / 100f
    val blurIntensity = blurIntensityFactor(draftBlur)
    val glassMode = LocalGlassMode.current
    val previewBackdrop = rememberLiquidBackdrop()
    val previewBlurBackdrop = rememberBlurBackdrop()
    val hyperPreview = glassMode == GlassMode.Hyper && previewBlurBackdrop != null
    val iconTint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val shownPercent = when (kind) {
        GlassTuningKind.Intensity -> draftGlass
        GlassTuningKind.Blur -> draftBlur
        GlassTuningKind.Transparency -> draftTransparency
        GlassTuningKind.CardTransparency -> draftCardTransparency
    }
    val titleRes = when (kind) {
        GlassTuningKind.Intensity -> R.string.glass_intensity
        GlassTuningKind.Blur -> R.string.blur_intensity
        GlassTuningKind.Transparency -> R.string.glass_transparency
        GlassTuningKind.CardTransparency -> R.string.card_transparency
    }
    val descRes = when (kind) {
        GlassTuningKind.Intensity -> R.string.glass_intensity_desc
        GlassTuningKind.Blur -> R.string.blur_intensity_desc
        GlassTuningKind.Transparency -> R.string.glass_transparency_desc
        GlassTuningKind.CardTransparency -> R.string.card_transparency_desc
    }
    val valueRange = when (kind) {
        GlassTuningKind.Intensity -> GlassIntensityRange
        GlassTuningKind.Blur -> BlurIntensityRange
        GlassTuningKind.Transparency -> GlassTransparencyRange
        GlassTuningKind.CardTransparency -> GlassTransparencyRange
    }
    // Only the transparency page previews the capsule fill; the other two keep clear glass
    // so refraction and blur are not mixed up with tint opacity.
    val previewTint = if (kind == GlassTuningKind.Transparency) {
        ZeroTheme.colors.card.copy(alpha = glassSurfaceAlpha(draftTransparency))
    } else {
        Color.Unspecified
    }
    val previewContent = if (hyperPreview) ZeroTheme.colors.content else Color.White

    val columnState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(columnState)
            .padding(pad)
            .padding(horizontal = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(236.dp)
                .clip(RoundedCornerShape(28.dp)),
        ) {
            Image(
                painter = painterResource(R.drawable.glass_preview),
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .liquidSource(previewBackdrop)
                    .blurSource(previewBlurBackdrop),
                contentScale = ContentScale.Crop,
            )
            if (kind == GlassTuningKind.CardTransparency) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(56.dp)
                        .squircleSurface(
                            MiuixTheme.colorScheme.surfaceContainer.copy(
                                alpha = cardSurfaceAlpha(draftCardTransparency),
                            ),
                            24.dp,
                            24.dp,
                            24.dp,
                            24.dp,
                        )
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Search.vector(),
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.glass_preview_search),
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .then(
                                if (hyperPreview) {
                                    Modifier.hyperGlass(previewBlurBackdrop, 22.dp, blurIntensity)
                                } else {
                                    Modifier.liquidGlass(
                                        backdrop = previewBackdrop,
                                        shape = { Capsule() },
                                        tint = previewTint,
                                        intensity = intensity,
                                        blurIntensity = blurIntensity,
                                    )
                                },
                            )
                            .size(44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(imageVector = MiuixIcons.Symbol.Sort1.vector(), contentDescription = null, tint = previewContent)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (hyperPreview) {
                                    Modifier.hyperGlass(previewBlurBackdrop, 22.dp, blurIntensity)
                                } else {
                                    Modifier.liquidGlass(
                                        backdrop = previewBackdrop,
                                        shape = { Capsule() },
                                        tint = previewTint,
                                        intensity = intensity,
                                        blurIntensity = blurIntensity,
                                    )
                                },
                            )
                            .height(44.dp)
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Search.vector(),
                            contentDescription = null,
                            tint = previewContent.copy(alpha = 0.85f),
                        )
                        Text(
                            text = stringResource(R.string.glass_preview_search),
                            color = previewContent.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        Card(            cornerRadius = 26.dp,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(titleRes),
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$shownPercent%",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    GlassScaleIcon(filled = false, tint = iconTint)
                    LiquidSlider(
                        value = sliderValue,
                        onValueChange = { value ->
                            val percent = (value * 100f).roundToInt()
                            when (kind) {
                                GlassTuningKind.Intensity -> draftGlass = percent
                                GlassTuningKind.Blur -> draftBlur = percent
                                GlassTuningKind.Transparency -> draftTransparency = percent.coerceIn(0, 100)
                                GlassTuningKind.CardTransparency -> draftCardTransparency = percent.coerceIn(0, 100)
                            }
                        },
                        onValueChangeFinished = {
                            when (kind) {
                                GlassTuningKind.Intensity -> controller.setGlassIntensity(draftGlass)
                                GlassTuningKind.Blur -> controller.setBlurIntensity(draftBlur)
                                GlassTuningKind.Transparency -> controller.setGlassTransparency(draftTransparency)
                                GlassTuningKind.CardTransparency -> controller.setCardTransparency(draftCardTransparency)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        valueRange = valueRange,
                        trackHeight = 8.dp,
                        knobWidth = 40.dp,
                        knobHeight = 28.dp,
                        tickCount = 3,
                        intensity = intensity,
                    )
                    GlassScaleIcon(filled = true, tint = iconTint)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = stringResource(descRes),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun GlassScaleIcon(filled: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val stroke = 1.6f.dp.toPx()
        val box = size.minDimension * 0.66f
        val radius = CornerRadius(4f.dp.toPx())
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width - box, 0f),
            size = Size(box, box),
            cornerRadius = radius,
            style = Stroke(stroke),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(0f, size.height - box),
            size = Size(box, box),
            cornerRadius = radius,
            style = if (filled) Fill else Stroke(stroke),
        )
    }
}

/** About page with version and open-source information. */
@Composable
fun AboutPage(
    pad: PaddingValues,
    onLicenses: () -> Unit,
) {
    val controller = LocalAppController.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scrollProgress by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                val header = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                if (header != null && header.size > 0) {
                    (listState.firstVisibleItemScrollOffset.toFloat() / header.size).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }
    }

    BgEffectBackground(
        dynamicBackground = true,
        modifier = Modifier.fillMaxSize(),
        isFullSize = true,
        alpha = { 1f - scrollProgress },
        tint = if (controller.monet) MiuixTheme.colorScheme.primary else null,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = pad,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(28.dp))
                    Image(
                        painter = painterResource(R.drawable.ic_logo),
                        contentDescription = stringResource(R.string.app_icon),
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(22.dp)),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(28.dp))
                }
            }
            item {
                ListCard(RowCardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.my_homepage),
                        startAction = { PreferenceIcon(SettingIcons.contributors) },
                        summary = stringResource(R.string.my_homepage_sub),
                        onClick = { openDownload(context, AUTHOR_HOMEPAGE_URL) },
                    )
                }
            }
            item {
                ListCard(RowCardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.project_homepage),
                        startAction = { PreferenceIcon(SettingIcons.github) },
                        summary = stringResource(R.string.project_homepage_sub),
                        onClick = { openDownload(context, PROJECT_HOMEPAGE_URL) },
                    )
                }
            }
            item {
                ListCard(RowCardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.open_source_licenses),
                        startAction = { PreferenceIcon(SettingIcons.licenses) },
                        summary = stringResource(R.string.licenses_sub),
                        onClick = onLicenses,
                    )
                }
            }
        }
    }
}

/** Links shown on the About page. */
private const val AUTHOR_HOMEPAGE_URL = "https://github.com/MTK6891"
private const val PROJECT_HOMEPAGE_URL = "https://github.com/MTK6891/MuteSee"

@Composable
private fun LicenseChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

/** Open source license list collected at build time. */
@Composable
fun LicensesPage(pad: PaddingValues) {
    val context = LocalContext.current
    val libraries by produceState<List<Library>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val json = context.resources.openRawResource(R.raw.aboutlibraries)
                    .bufferedReader().use { it.readText() }
                Libs.Builder().withJson(json).build().libraries.sortedBy { it.name.lowercase() }
            }.getOrDefault(emptyList())
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = pad) {
        item { SectionTitle(stringResource(R.string.dependencies_title)) }
        val loaded = libraries
        if (loaded == null) {
            item {
                Text(
                    text = stringResource(R.string.loading),
                    modifier = Modifier.padding(16.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else {
            items(loaded, key = { it.uniqueId }) { library -> LicenseCard(library) }
        }
    }
}

@Composable
private fun LicenseCard(library: Library) {
    val context = LocalContext.current
    val author = library.developers.mapNotNull { it.name }.joinToString().ifEmpty {
        library.organization?.name.orEmpty()
    }
    val license = library.licenses.firstOrNull()?.name
    val url = library.website ?: library.scm?.url ?: library.licenses.firstOrNull()?.url
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        pressFeedbackType = PressFeedback.Sink,
        showIndication = url != null,
        onClick = url?.let { target -> { openDownload(context, target) } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = library.name,
                modifier = Modifier.weight(1f),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            library.artifactVersion?.let { version ->
                Spacer(Modifier.width(10.dp))
                Text(
                    text = version,
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (author.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(text = author, fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (license != null) {
            Spacer(Modifier.height(14.dp))
            LicenseChip(license)
        }
    }
}
