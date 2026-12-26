package com.mutesee.feature.search

import com.mutesee.feature.main.dockPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import android.widget.Toast
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.mutesee.R
import com.mutesee.ZeroApp
import com.mutesee.core.vector
import com.mutesee.feature.common.EmptyState
import com.mutesee.feature.common.PrecheckSheet
import com.mutesee.feature.common.SongCover
import com.mutesee.feature.recognize.PrecheckTrack
import com.mutesee.feature.recognize.PrecheckUiState
import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.PrecheckOutcome
import com.mutesee.core.source.PrecheckRequest
import com.mutesee.core.source.PrecheckState
import com.mutesee.data.download.DownloadRequest
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LinearProgressIndicator
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.StateSwap
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Search
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Tab 3 (搜索): manual keyword search across all seven platforms, grouped by platform tabs. */
@Composable
fun SearchScreen(
    controller: SearchController,
    onPlay: (List<SongItem>, Int, String?) -> Unit,
    bottomPadding: Dp,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = remember(context) { (context.applicationContext as ZeroApp).container }
    var precheck by remember { mutableStateOf<PrecheckUiState?>(null) }
    var precheckToken by remember { mutableStateOf(0) }
    var precheckJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            precheckToken++
            precheckJob?.cancel()
        }
    }
    fun launchPrecheck(state: PrecheckUiState) {
        val token = ++precheckToken
        precheckJob?.cancel()
        precheck = state
        val requests = state.tracks.map {
            PrecheckRequest(it.id, it.source, it.rid, state.level, it.title, it.artist)
        }
        precheckJob = scope.launch {
            val finalOutcomes = LinkedHashMap<String, PrecheckOutcome>()
            try {
                container.precheckManager.precheck(
                    requests = requests,
                    autoFallback = true,
                ) { done, _, outcome ->
                    if (token != precheckToken) return@precheck
                    finalOutcomes[outcome.key] = outcome
                    val current = precheck
                    if (current != null) {
                        precheck = current.copy(
                            done = done,
                            outcomes = current.outcomes + (outcome.key to outcome),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The sheet simply stays on its pending state if the check itself fails.
            }
            if (token != precheckToken) return@launch
            val current = precheck
            if (current != null) {
                precheck = current.copy(
                    running = false,
                    done = requests.size,
                    outcomes = finalOutcomes,
                )
            }
        }
    }
    val startDownload: (SongItem) -> Unit = { song ->
        // Start from the user's preferred download quality (default lossless) instead of the
        // platform's highest; picking another level inside the sheet still overrides it.
        val preferred = container.settings.settings.value.searchQuality
            .takeIf { it.isNotBlank() } ?: LevelPolicy.DEFAULT_LEVEL
        val track = PrecheckTrack(
            id = "${song.source}:${song.rid}",
            title = song.name,
            artist = song.artist,
            source = song.source,
            rid = song.rid,
            level = preferred,
            album = song.album,
            coverUrl = song.pic,
        )
        launchPrecheck(
            PrecheckUiState(
                tracks = listOf(track),
                level = preferred,
                running = true,
            ),
        )
    }
    val submit = {
        focusManager.clearFocus()
        keyboard?.hide()
        controller.search()
    }

    val sourceIds = SourceConfig.allSourceIds()
    val summaries = remember(controller.outcomes, controller.searching, sourceIds) {
        platformSummaries(controller.outcomes, controller.searching)
    }
    ZeroPageFrame(
        title = stringResource(R.string.tab_search),
        bottomInset = bottomPadding,
        header = {
            Column(modifier = Modifier.fillMaxWidth()) {
                SearchBar(controller = controller, onSubmit = submit)
                if (controller.searching) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .height(2.dp),
                    )
                }
                if (controller.keyword.isNotEmpty()) {
                    // The platform chips live in the glass header as well, so the blur runs
                    // from the top bar down to the bottom of the tabs.
                    PlatformTabs(
                        controller = controller,
                        summaries = summaries,
                    )
                }
            }
        },
    ) { padding ->
        val topInset = padding.calculateTopPadding()
        // Entering the first query or clearing it back to the hint is a soft focus change
        // instead of the page contents snapping between two completely different layouts.
        StateSwap(
            state = controller.keyword.isEmpty(),
            modifier = Modifier.fillMaxSize(),
            label = "searchQuerySwap",
        ) { empty ->
            if (empty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(dockPadding(top = topInset, bottom = bottomPadding)),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = MiuixIcons.Symbol.Search.vector(),
                        title = stringResource(R.string.search_initial_title),
                        description = stringResource(R.string.search_initial_sub, SourceConfig.allSourceIds().size),
                    )
                }
            } else {
                SearchResults(
                    controller = controller,
                    summaries = summaries,
                    onPlay = { songs, index -> onPlay(songs, index, null) },
                    onDownload = startDownload,
                    bottomPadding = bottomPadding,
                    topPadding = topInset,
                )
            }
        }
    }

    precheck?.let { state ->
        val closeSheet = {
            precheckToken++
            precheckJob?.cancel()
            precheckJob = null
            precheck = null
        }
        val lastEnqueueAt = remember { longArrayOf(0L) }
        val enqueue = { onlyAvailable: Boolean ->
            // A double tap can arrive before recomposition disables the button again.
            val now = android.os.SystemClock.uptimeMillis()
            if (!state.running && now - lastEnqueueAt[0] > 600L) {
                lastEnqueueAt[0] = now
                val requests = ArrayList<DownloadRequest>()
                var switchedCount = 0
                var degradedCount = 0
                for (track in state.tracks) {
                    val outcome = state.outcomes[track.id]
                    if (outcome?.state == PrecheckState.Available) {
                        if (outcome.noSourceForLevel) {
                            degradedCount++
                        } else if (outcome.switched) {
                            switchedCount++
                        }
                        requests.add(
                            DownloadRequest(
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                source = outcome.source,
                                rid = outcome.rid,
                                level = outcome.levelActual ?: track.level,
                                coverUrl = track.coverUrl,
                                expectedAvailable = true,
                            ),
                        )
                    } else if (!onlyAvailable) {
                        requests.add(
                            DownloadRequest(
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                source = track.source,
                                rid = track.rid,
                                level = outcome?.levelActual
                                    ?: track.level.takeUnless { it == LevelPolicy.AUTO_LEVEL }
                                    ?: LevelPolicy.DEFAULT_LEVEL,
                                coverUrl = track.coverUrl,
                                expectedAvailable = false,
                            ),
                        )
                    }
                }
                val queued = container.downloadEngine.enqueue(requests)
                if (queued > 0) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.download_added, queued),
                        Toast.LENGTH_SHORT,
                    ).show()
                    if (switchedCount > 0) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.download_switched_sources_toast, switchedCount),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    if (degradedCount > 0) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.download_degraded_songs_toast, degradedCount),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                closeSheet()
            }
        }
        PrecheckSheet(
            precheck = state,
            onPickLevel = { level ->
                val current = precheck
                if (current != null && current.level != level) {
                    launchPrecheck(
                        current.copy(
                            level = level,
                            running = true,
                            done = 0,
                            outcomes = emptyMap(),
                        ),
                    )
                }
            },
            onDismiss = closeSheet,
            onDownloadAvailable = { enqueue(true) },
            onDownloadAll = { enqueue(false) },
        )
    }
}

@Suppress("DEPRECATION") // The value-based field is still the simplest way to drive the search field.
@Composable
private fun SearchBar(controller: SearchController, onSubmit: () -> Unit) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .clip(Capsule())
                .background(colors.card)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Search.vector(),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.contentMuted,
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = controller.queryText,
                onValueChange = { controller.queryState.setTextAndPlaceCursorAtEnd(it) },
                modifier = Modifier.weight(1f),
                textStyle = ZeroTheme.typography.body.copy(color = colors.content),
                cursorBrush = SolidColor(colors.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (controller.queryText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_hint),
                                style = ZeroTheme.typography.body,
                                color = colors.contentMuted,
                                maxLines = 1,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            // Fixed slot: the clear action springs in and out inside it, so the field text
            // never narrows or lurches when the first character is typed or deleted.
            Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = controller.queryText.isNotEmpty(),
                    enter = if (reducedMotion) {
                        fadeIn(tween(100))
                    } else {
                        fadeIn(tween(140, easing = FastOutSlowInEasing)) +
                            scaleIn(
                                animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
                                initialScale = 0.6f,
                            )
                    },
                    exit = if (reducedMotion) {
                        fadeOut(tween(80))
                    } else {
                        fadeOut(tween(110, easing = FastOutSlowInEasing)) +
                            scaleOut(tween(140, easing = FastOutSlowInEasing), targetScale = 0.6f)
                    },
                ) {
                    IconButton(
                        onClick = controller::clearQuery,
                        modifier = Modifier.size(36.dp),
                        minWidth = 36.dp,
                        minHeight = 36.dp,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Close1.vector(),
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(18.dp),
                            tint = colors.contentMuted,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        TextButton(
            text = stringResource(R.string.search_action),
            onClick = onSubmit,
            enabled = controller.queryText.isNotBlank(),
            variant = ButtonVariant.Primary,
            minWidth = 64.dp,
            minHeight = 52.dp,
        )
    }
}

@Composable
private fun PlatformTabs(controller: SearchController, summaries: List<PlatformSummary>) {
    val selected = controller.selectedPlatform
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val total = totalSongCount(summaries)
        val allState = when {
            summaries.any { it.state == PlatformLoadState.Ready } -> PlatformLoadState.Ready
            summaries.all { it.state == PlatformLoadState.Failed } && summaries.isNotEmpty() -> PlatformLoadState.Failed
            else -> PlatformLoadState.Pending
        }
        PlatformChip(
            label = stringResource(R.string.search_all),
            count = total.takeIf { !controller.searching || it > 0 },
            state = allState,
            selected = selected == ALL_PLATFORMS,
            onClick = { controller.selectPlatform(ALL_PLATFORMS) },
        )
        summaries.forEach { summary ->
            val name = sourceShortNameRes(summary.id)?.let { stringResource(it) }
                ?: SourceConfig.source(summary.id)?.name
                ?: summary.id
            PlatformChip(
                label = name,
                count = summary.count,
                state = summary.state,
                selected = selected == summary.id,
                onClick = { controller.selectPlatform(summary.id) },
            )
        }
    }
}

@Composable
private fun PlatformChip(
    label: String,
    count: Int?,
    state: PlatformLoadState,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val container by animateColorAsState(
        targetValue = when {
            selected -> colors.accent
            state == PlatformLoadState.Failed -> colors.danger.copy(alpha = 0.10f)
            else -> colors.card
        },
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "platformChipContainer",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            selected -> colors.onAccent
            state == PlatformLoadState.Failed -> colors.danger
            else -> colors.content
        },
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "platformChipForeground",
    )
    Row(
        modifier = Modifier
            .animateContentSize(tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing))
            .clip(Capsule())
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ZeroTheme.typography.label,
            color = foreground,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
        when {
            count != null -> {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = count.toString(),
                    style = ZeroTheme.typography.caption,
                    color = foreground.copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
            state == PlatformLoadState.Pending -> {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "…",
                    style = ZeroTheme.typography.caption,
                    color = foreground.copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
            state == PlatformLoadState.Failed -> {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "!",
                    style = ZeroTheme.typography.caption,
                    color = if (selected) foreground else colors.danger,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    controller: SearchController,
    summaries: List<PlatformSummary>,
    onPlay: (List<SongItem>, Int) -> Unit,
    onDownload: (SongItem) -> Unit,
    bottomPadding: Dp,
    topPadding: Dp,
) {
    val selected = controller.selectedPlatform
    if (selected == ALL_PLATFORMS) {
        val songs = remember(controller.outcomes, summaries) { allSongs(controller.outcomes) }
        val panel = when {
            songs.isNotEmpty() -> SearchPanel.Results
            controller.searching -> SearchPanel.Loading
            summaries.isNotEmpty() && summaries.all { it.state == PlatformLoadState.Failed } -> SearchPanel.Failed
            else -> SearchPanel.Empty
        }
        StateSwap(
            state = panel,
            modifier = Modifier.fillMaxSize(),
            label = "searchAllPanel",
        ) { current ->
            when (current) {
                SearchPanel.Loading -> LoadingPanel(
                    text = stringResource(R.string.search_searching),
                    bottomPadding = bottomPadding,
                    topPadding = topPadding,
                )
                SearchPanel.Failed -> PlatformFailedPanel(
                    onRetry = controller::search,
                    bottomPadding = bottomPadding,
                    topPadding = topPadding,
                )
                SearchPanel.Empty -> Box(
                    modifier = Modifier.fillMaxSize()
                        .padding(dockPadding(top = topPadding, bottom = bottomPadding)),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = MiuixIcons.Symbol.Search.vector(),
                        title = stringResource(R.string.search_empty_title),
                        description = stringResource(R.string.search_empty_sub),
                        compact = true,
                    )
                }
                SearchPanel.Results -> SongResultsList(
                    songs = songs,
                    showPlatform = true,
                    searching = controller.searching,
                    bottomPadding = bottomPadding,
                    topPadding = topPadding,
                    onPlay = onPlay,
                    onDownload = onDownload,
                )
            }
        }
        return
    }

    val outcome = controller.outcomes[selected]
    val songs = platformSongs(controller.outcomes, selected)
    val panel = when {
        outcome?.result != null && songs.isEmpty() -> SearchPanel.Empty
        outcome?.result != null -> SearchPanel.Results
        controller.searching -> SearchPanel.Loading
        else -> SearchPanel.Failed
    }
    StateSwap(
        state = panel,
        modifier = Modifier.fillMaxSize(),
        label = "searchPlatformPanel",
    ) { current ->
        when (current) {
            SearchPanel.Results -> SongResultsList(
                songs = songs,
                showPlatform = false,
                searching = false,
                bottomPadding = bottomPadding,
                topPadding = topPadding,
                onPlay = onPlay,
                onDownload = onDownload,
            )
            SearchPanel.Empty -> Box(
                modifier = Modifier.fillMaxSize()
                    .padding(dockPadding(top = topPadding, bottom = bottomPadding)),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = MiuixIcons.Symbol.Search.vector(),
                    title = stringResource(R.string.search_empty_title),
                    description = stringResource(R.string.search_empty_sub),
                    compact = true,
                )
            }
            SearchPanel.Loading -> LoadingPanel(
                text = stringResource(R.string.search_searching),
                bottomPadding = bottomPadding,
                topPadding = topPadding,
            )
            SearchPanel.Failed -> PlatformFailedPanel(
                onRetry = controller::search,
                bottomPadding = bottomPadding,
                topPadding = topPadding,
            )
        }
    }
}

private enum class SearchPanel { Loading, Failed, Empty, Results }

/**
 * Result list shared by the "all platforms" and single-platform views. Rows that arrive
 * later (the other platforms finishing) appear in place. [Modifier.animateItem] handles
 * removals and re-ordering when a platform chip changes which list is shown.
 */
@Composable
private fun SongResultsList(
    songs: List<SongItem>,
    showPlatform: Boolean,
    searching: Boolean,
    bottomPadding: Dp,
    topPadding: Dp,
    onPlay: (List<SongItem>, Int) -> Unit,
    onDownload: (SongItem) -> Unit,
) {
    val rowKeys = remember(songs) { searchRowKeys(songs) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = dockPadding(top = topPadding + 4.dp, bottom = bottomPadding + 72.dp),
    ) {
        itemsIndexed(songs, key = { index, _ -> rowKeys[index] }, contentType = { _, _ -> "song" }) { index, song ->
            SongRow(
                song = song,
                showPlatform = showPlatform,
                onClick = { onPlay(songs, index) },
                onDownload = { onDownload(song) },
                modifier = Modifier
                                        .animateItem(
                fadeInSpec = tween(200, easing = FastOutSlowInEasing),
                fadeOutSpec = tween(150, easing = FastOutSlowInEasing),
            ),
            )
        }
        if (searching) {
            item(key = "search-more") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        color = ZeroTheme.colors.accent,
                        size = 16.dp,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.search_searching),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingPanel(text: String, bottomPadding: Dp, topPadding: Dp = 0.dp) {
    Column(
        modifier = Modifier.fillMaxSize().padding(dockPadding(top = topPadding, bottom = bottomPadding)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LoadingIndicator(
            modifier = Modifier.size(28.dp),
            color = ZeroTheme.colors.accent,
            size = 28.dp,
            strokeWidth = 3.dp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            style = ZeroTheme.typography.body,
            color = ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PlatformFailedPanel(onRetry: () -> Unit, bottomPadding: Dp, topPadding: Dp = 0.dp) {
    // Scrollable so the retry button is never squeezed to zero height on short screens.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(dockPadding(top = topPadding, bottom = bottomPadding))
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        EmptyState(
            icon = MiuixIcons.Symbol.Error1.vector(),
            title = stringResource(R.string.search_platform_failed),
            description = stringResource(R.string.search_platform_failed_sub),
            compact = true,
            scrollable = false,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(
            text = stringResource(R.string.retry),
            onClick = onRetry,
            variant = ButtonVariant.Primary,
            minWidth = 140.dp,
            minHeight = 48.dp,
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SongRow(
    song: SongItem,
    showPlatform: Boolean,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = if (!showPlatform) "" else sourceShortNameRes(song.source)?.let { stringResource(it) }
        ?: SourceConfig.source(song.source)?.name
        ?: song.source
    val quality = songHighestLevel(song)?.let { level ->
        levelLabelRes(level)?.let { stringResource(it) } ?: levelFallbackName(level)
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(10.dp),
        pressFeedbackType = PressFeedback.Sink,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SongCover(song = song, size = 52.dp, corner = 14.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = song.name,
                        modifier = Modifier.weight(1f),
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.content,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        if (song.duration.isNotBlank()) {
                            Text(
                                text = song.duration,
                                style = ZeroTheme.typography.caption,
                                color = ZeroTheme.colors.contentMuted,
                                maxLines = 1,
                            )
                        }
                        IconButton(
                            onClick = onDownload,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Download.vector(),
                                contentDescription = stringResource(R.string.recognize_download),
                                modifier = Modifier.size(18.dp),
                                tint = ZeroTheme.colors.accent,
                            )
                        }
                    }
                }
                val subtitle = remember(song.artist, song.album) {
                    when {
                        song.artist.isBlank() -> song.album.takeUnless { it.isBlank() }.orEmpty()
                        song.album.isBlank() -> song.artist
                        else -> "${song.artist} · ${song.album}"
                    }
                }
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showPlatform || quality != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showPlatform) Badge(text = platform, accent = false)
                        if (quality != null) Badge(text = quality, accent = true)
                    }
                }
            }
        }
    }
}


