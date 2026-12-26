package com.mutesee.feature.settings

import com.mutesee.feature.main.dockPadding
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mutesee.R
import com.mutesee.BuildConfig
import com.mutesee.MainActivity
import com.mutesee.ZeroApp
import com.mutesee.feature.player.CacheLimitOptionsMb
import com.mutesee.feature.player.PlaybackQualityOptions
import com.mutesee.feature.player.cacheLimitIndex
import com.mutesee.feature.player.formatCacheSize
import com.mutesee.feature.player.playbackQualityIndex
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.navigation.AppRoute
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.DropdownPreference
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.PreferenceIcon
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.SettingIcons
import com.zeroui.kit.components.SwitchPreference
import com.zeroui.kit.components.ZeroPageFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardModifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

@StringRes
internal fun cacheLimitLabelRes(mb: Int): Int = when (mb) {
    128 -> R.string.cache_limit_128
    256 -> R.string.cache_limit_256
    512 -> R.string.cache_limit_512
    1024 -> R.string.cache_limit_1024
    else -> R.string.cache_limit_2048
}

/** Tab 4 (设置): appearance, playback cache and about entries. */
@Composable
fun SettingsTabScreen(bottomPadding: Dp, onNavigate: (AppRoute) -> Unit) {
    val controller = LocalAppController.current
    val context = LocalContext.current
    val container = remember(context) { (context.applicationContext as ZeroApp).container }
    val cache = remember(container) { container.audioCache }
    val customSources by remember(container) { container.customSourceRepository.observe() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var showCustomSources by remember { mutableStateOf(false) }
    var showGatewayConfig by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var usedBytes by remember { mutableLongStateOf(0L) }
    var confirmClear by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    // Only poll the cache size while this screen is RESUMED. The old unconditional
    // loop kept an IO task alive even when the app was backgrounded or another tab
    // was showing; repeatOnLifecycle cancels it automatically when leaving RESUMED.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(refreshTick, lifecycle, listState, cache) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                !listState.isScrollInProgress &&
                    listState.layoutInfo.visibleItemsInfo.any { it.key == "settings-cache" }
            }.collectLatest { visible ->
                if (visible) while (true) {
                    usedBytes = withContext(Dispatchers.IO) { cache.usedBytes() }
                    delay(1500)
                }
            }
        }
    }

    val limitIndex = cacheLimitIndex(controller.observe { it.cacheLimitMb })
    val limitMb = CacheLimitOptionsMb[limitIndex]

    ZeroPageFrame(
        title = stringResource(R.string.tab_settings),
    ) { padding ->
        // Let the list glide under the floating glass bar instead of stopping at a hard edge.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = dockPadding(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + bottomPadding + 12.dp,
            ),
        ) {
            item(key = "label-appearance", contentType = "heading") { SectionTitle(stringResource(R.string.appearance)) }
            item(key = "settings-appearance", contentType = "appearance") {
                ListCard(CardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.theme_settings),
                        summary = stringResource(R.string.theme_settings_sub),
                        startAction = { PreferenceIcon(SettingIcons.theme) },
                        onClick = { onNavigate(AppRoute.Theme) },
                    )
                    SwitchPreference(
                        title = stringResource(R.string.bottom_bar_labels),
                        summary = stringResource(R.string.bottom_bar_labels_sub),
                        startAction = { PreferenceIcon(SettingIcons.navLabels) },
                        checked = controller.bottomBarLabels,
                        onCheckedChange = controller::setBottomBarLabels,
                    )
                    if (BuildConfig.DEBUG) {
                        SwitchPreference(
                            title = stringResource(R.string.debug_frame_meter),
                            summary = stringResource(R.string.debug_frame_meter_summary),
                            startAction = { PreferenceIcon(SettingIcons.tune) },
                            checked = MainActivity.showFrameMeter.value,
                            onCheckedChange = { MainActivity.showFrameMeter.value = it },
                        )
                    }
                }
            }
            item(key = "label-cache", contentType = "heading") { SectionTitle(stringResource(R.string.cache_section)) }
            item(key = "settings-cache", contentType = "cache") {
                ListCard(CardModifier) {
                    DropdownPreference(
                        title = stringResource(R.string.cache_limit),
                        summary = stringResource(R.string.cache_limit_sub),
                        startAction = { PreferenceIcon(SettingIcons.layers) },
                        items = CacheLimitOptionsMb.map { stringResource(cacheLimitLabelRes(it)) },
                        selectedIndex = limitIndex,
                        onSelectedIndexChange = { index ->
                            val newMb = CacheLimitOptionsMb[index]
                            if (newMb != controller.cacheLimitMb) {
                                controller.setCacheLimitMb(newMb)
                                refreshTick++
                                scope.launch {
                                    cache.trimToLimit()
                                    usedBytes = withContext(Dispatchers.IO) { cache.usedBytes() }
                                }
                            }
                        },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.cache_clear),
                        summary = stringResource(
                            R.string.cache_clear_sub,
                            formatCacheSize(usedBytes),
                            formatCacheSize(limitMb.toLong() * 1024L * 1024L),
                        ),
                        startAction = { PreferenceIcon(SettingIcons.reset) },
                        onClick = { confirmClear = true },
                    )
                }
            }
            item(key = "label-playback", contentType = "heading") { SectionTitle(stringResource(R.string.playback_section)) }
            item(key = "settings-playback", contentType = "playback") {
                ListCard(CardModifier) {
                    val qualityLabels = PlaybackQualityOptions.map { level ->
                        if (level.isBlank()) {
                            stringResource(R.string.search_quality_auto)
                        } else {
                            levelLabelRes(level)?.let { stringResource(it) } ?: levelFallbackName(level)
                        }
                    }
                    DropdownPreference(
                        title = stringResource(R.string.playback_default_quality),
                        summary = stringResource(R.string.playback_default_quality_sub),
                        startAction = { PreferenceIcon(SettingIcons.tune) },
                        items = qualityLabels,
                        selectedIndex = playbackQualityIndex(controller.playbackQuality),
                        onSelectedIndexChange = { index ->
                            controller.setPlaybackQuality(PlaybackQualityOptions[index])
                        },
                    )
                }
            }
            item(key = "label-download", contentType = "heading") { SectionTitle(stringResource(R.string.download_section)) }
            item(key = "settings-download", contentType = "download") { DownloadSettingsCard(CardModifier) }
            item(key = "label-source", contentType = "heading") { SectionTitle(stringResource(R.string.source_section)) }
            item(key = "settings-source", contentType = "source") {
                ListCard(CardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.custom_sources_title),
                        summary = if (customSources.isEmpty()) {
                            stringResource(R.string.custom_sources_entry_empty)
                        } else {
                            stringResource(
                                R.string.custom_sources_count,
                                customSources.count { it.enabled },
                                customSources.size,
                            )
                        },
                        startAction = { PreferenceIcon(SettingIcons.share) },
                        onClick = { showCustomSources = true },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.gateway_title),
                        summary = if (container.gatewayConfigRepository.current().gatewayReady) {
                            stringResource(R.string.gateway_entry_configured)
                        } else {
                            stringResource(R.string.gateway_entry_unconfigured)
                        },
                        startAction = { PreferenceIcon(SettingIcons.importData) },
                        onClick = { showGatewayConfig = true },
                    )
                }
            }
            item(key = "label-others", contentType = "heading") { SectionTitle(stringResource(R.string.others)) }
            item(key = "settings-others", contentType = "others") {
                ListCard(CardModifier) {
                    ArrowPreference(
                        title = stringResource(R.string.runtime_log_title),
                        summary = stringResource(R.string.runtime_log_entry_sub),
                        startAction = { PreferenceIcon(SettingIcons.appLog) },
                        onClick = { onNavigate(AppRoute.RuntimeLog) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.about),
                        summary = stringResource(R.string.about_sub),
                        startAction = { PreferenceIcon(SettingIcons.about) },
                        onClick = { onNavigate(AppRoute.About) },
                    )
                }
            }
        }
    }

    if (showCustomSources) {
        CustomSourcesDialog(
            repository = container.customSourceRepository,
            onDismiss = { showCustomSources = false },
        )
    }

    if (showGatewayConfig) {
        GatewayConfigDialog(
            repository = container.gatewayConfigRepository,
            onDismiss = { showGatewayConfig = false },
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.cache_clear_confirm_title),
            message = stringResource(R.string.cache_clear_confirm_message),
            confirmText = stringResource(R.string.cache_clear),
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                scope.launch {
                    cache.clear()
                    usedBytes = withContext(Dispatchers.IO) { cache.usedBytes() }
                    Toast.makeText(context, R.string.cache_clear_done, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}
