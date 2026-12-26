package com.mutesee.feature.downloads

import com.mutesee.feature.main.dockPadding
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.annotation.StringRes
import android.widget.Toast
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.mutesee.R
import com.mutesee.ZeroApp
import com.mutesee.core.vector
import com.mutesee.data.download.DownloadStatus
import com.mutesee.data.download.DownloadTaskEntity
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.feature.common.EmptyState
import com.mutesee.feature.common.SongCover
import com.mutesee.feature.main.MainTab
import com.mutesee.feature.main.mainTabIcon
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.feature.search.sourceShortNameRes
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LinearProgressIndicator
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.StateSwap
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search

/** Tab 2 (下载): one flat list of active tasks (live progress, pause/resume) and history. */
@Composable
fun DownloadsScreen(bottomPadding: Dp) {
    val context = LocalContext.current
    val container = remember(context) { (context.applicationContext as ZeroApp).container }
    val engine = container.downloadEngine
    val scope = rememberCoroutineScope()
    val tasks by engine.tasks.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(DownloadFilter.ALL) }
    val projection = remember(query, filter) { DownloadRows(query, filter) }
    val visible = remember(tasks, projection) { projection.project(tasks) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadTaskEntity?>(null) }
    var pendingTagEdit by remember { mutableStateOf<DownloadTaskEntity?>(null) }


    ZeroPageFrame(
        title = stringResource(R.string.tab_downloads),
        bottomInset = bottomPadding,
    ) { padding ->
        StateSwap(
            state = tasks.isEmpty(),
            modifier = Modifier.fillMaxSize(),
            label = "downloadsEmptySwap",
        ) { empty ->
            if (empty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(dockPadding(padding.calculateTopPadding(), padding.calculateBottomPadding())),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = mainTabIcon(MainTab.Downloads),
                        title = stringResource(R.string.downloads_placeholder_title),
                        description = stringResource(R.string.downloads_placeholder_sub),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = dockPadding(
                        top = padding.calculateTopPadding() + 4.dp,
                        bottom = padding.calculateBottomPadding() + 12.dp,
                    ),
                ) {
                    item(key = "download-toolbar") {
                        DownloadsToolbar(
                            query = query,
                            onQueryChange = { query = it },
                            filter = filter,
                            onFilterChange = { filter = it },
                            hasFinished = tasks.any { DownloadStatus.isFinished(it.status) },
                            onClearHistory = { confirmClear = true },
                        )
                    }
                    if (visible.isEmpty()) {
                        item(key = "download-no-matches") {
                            Text(
                                text = stringResource(R.string.download_no_matches),
                                style = ZeroTheme.typography.body,
                                color = ZeroTheme.colors.contentMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 40.dp),
                            )
                        }
                    } else {
                        itemsIndexed(visible, key = { _, task -> task.id }, contentType = { _, _ -> "download" }) { index, task ->
                            DownloadTaskRow(
                                task = task,
                                onPause = { engine.pause(task.id) },
                                onResume = { engine.resume(task.id) },
                                onCancel = { engine.cancel(task.id) },
                                onRetry = { engine.retry(task.id) },
                                onRemoveRequest = { pendingDelete = task },
                                onOpen = { openDownload(context, task) },
                                onEditTags = { pendingTagEdit = task },
                                modifier = Modifier
                                                                        .animateItem(
                fadeInSpec = tween(200, easing = FastOutSlowInEasing),
                fadeOutSpec = tween(150, easing = FastOutSlowInEasing),
            ),
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.download_clear_history_title),
            message = stringResource(R.string.download_clear_history_message),
            confirmText = stringResource(R.string.download_clear_history),
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                engine.clearHistory()
            },
        )
    }

    pendingDelete?.let { task ->
        DeleteDownloadDialog(
            task = task,
            onDismiss = { pendingDelete = null },
            onRemoveOnly = { engine.remove(task.id); pendingDelete = null },
            onRemoveWithFile = {
                val id = task.id
                pendingDelete = null
                engine.remove(id, deleteFile = true) {
                    scope.launch {
                        Toast.makeText(context, R.string.download_delete_file_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    pendingTagEdit?.let { task ->
        TagEditorDialog(task = task, onDismiss = { pendingTagEdit = null })
    }
}

@Composable
private fun DownloadsToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    filter: DownloadFilter,
    onFilterChange: (DownloadFilter) -> Unit,
    hasFinished: Boolean,
    onClearHistory: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(Capsule())
                    .background(colors.card)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Search.vector(),
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = colors.contentMuted,
                )
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    textStyle = ZeroTheme.typography.body.copy(color = colors.content),
                    cursorBrush = SolidColor(colors.accent),
                    singleLine = true,
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.download_search_hint),
                                    style = ZeroTheme.typography.caption,
                                    color = colors.contentMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                // The clear action grows out of the field's trailing edge and folds back into
                // it, so the search hint is never permanently squeezed to make room for it.
                androidx.compose.animation.AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = if (reducedMotion) {
                        fadeIn(tween(100))
                    } else {
                        fadeIn(tween(140, easing = FastOutSlowInEasing)) +
                            expandHorizontally(
                                tween(180, easing = FastOutSlowInEasing),
                                expandFrom = Alignment.End,
                            )
                    },
                    exit = if (reducedMotion) {
                        fadeOut(tween(80))
                    } else {
                        fadeOut(tween(110, easing = FastOutSlowInEasing)) +
                            shrinkHorizontally(
                                tween(150, easing = FastOutSlowInEasing),
                                shrinkTowards = Alignment.End,
                            )
                    },
                ) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(32.dp),
                        minWidth = 32.dp,
                        minHeight = 32.dp,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Close1.vector(),
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(16.dp),
                            tint = colors.contentMuted,
                        )
                    }
                }
            }
            if (hasFinished) {
                Spacer(Modifier.width(6.dp))
                TextButton(
                    text = stringResource(R.string.download_clear_history),
                    onClick = onClearHistory,
                    variant = ButtonVariant.Secondary,
                    minWidth = 0.dp,
                    minHeight = 40.dp,
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DownloadFilter.entries.forEach { item ->
                FilterChip(
                    label = stringResource(downloadFilterLabelRes(item)),
                    selected = item == filter,
                    onClick = { onFilterChange(item) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val container by animateColorAsState(
        targetValue = if (selected) colors.accentContainer else colors.card,
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "downloadFilterContainer",
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onAccentContainer else colors.content,
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "downloadFilterContent",
    )
    Row(
        modifier = Modifier
            .clip(Capsule())
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = ZeroTheme.typography.caption,
            color = content,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTaskEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemoveRequest: () -> Unit,
    onOpen: () -> Unit,
    onEditTags: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val active = DownloadStatus.isActive(task.status)
    val paused = task.status == DownloadStatus.PAUSED
    val pending = DownloadStatus.isPending(task.status)
    val platform = sourceShortNameRes(task.source)?.let { stringResource(it) }
        ?: SourceConfig.source(task.source)?.name
        ?: task.source
    val level = (task.actualLevel ?: task.requestedLevel).takeIf { it.isNotBlank() }
    val levelName = level?.let { lv -> levelLabelRes(lv)?.let { stringResource(it) } ?: levelFallbackName(lv) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            // Progress, error and finished panels differ in height; let the card breathe
            // between them instead of snapping the list around it.
            .animateContentSize(tween(220, easing = FastOutSlowInEasing)),
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            SongCover(source = task.source, pic = task.coverUrl, size = 50.dp, corner = 13.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = task.title,
                            style = ZeroTheme.typography.body,
                            color = colors.content,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = listOf(task.artist, platform)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = ZeroTheme.typography.caption,
                                color = colors.contentMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AnimatedContent(
                        targetState = active || paused,
                        transitionSpec = {
                            fadeIn(tween(180, delayMillis = 20, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(120, easing = FastOutSlowInEasing))
                        },
                        label = "downloadRowAction",
                    ) { running -> if (running) Row(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = if (paused) onResume else onPause,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = if (paused) {
                                    MiuixIcons.Symbol.Play.vector()
                                } else {
                                    MiuixIcons.Symbol.Pause.vector()
                                },
                                contentDescription = stringResource(
                                    if (paused) R.string.download_resume else R.string.download_pause,
                                ),
                                modifier = Modifier.size(16.dp),
                                tint = colors.contentMuted,
                            )
                        }
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Close1.vector(),
                                contentDescription = stringResource(R.string.download_cancel),
                                modifier = Modifier.size(16.dp),
                                tint = colors.contentMuted,
                            )
                        }
                    } else IconButton(
                        onClick = onRemoveRequest,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Delete.vector(),
                            contentDescription = stringResource(R.string.download_remove),
                            modifier = Modifier.size(16.dp),
                            tint = colors.contentMuted,
                        )
                    } }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Each status transition (queued → downloading → done) lands with a light
                    // spring on the badge instead of the label snapping in place.
                    AnimatedContent(
                        targetState = task.status,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                (fadeIn(tween(180, delayMillis = 30, easing = FastOutSlowInEasing)) +
                                    scaleIn(
                                        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
                                        initialScale = 0.84f,
                                    ))
                                    .togetherWith(fadeOut(tween(120, easing = FastOutSlowInEasing)))
                            }
                        },
                        contentAlignment = Alignment.CenterStart,
                        label = "downloadStatusBadge",
                    ) { status ->
                        Badge(
                            text = downloadStatusLabel(status),
                            accent = status != DownloadStatus.FAILED,
                        )
                    }
                    if (levelName != null) Badge(text = levelName, accent = false)
                    if (task.degraded) Badge(text = stringResource(R.string.download_degraded_badge), accent = false)
                }
                when {
                    pending -> {
                        Spacer(Modifier.height(6.dp))
                        val fraction = when {
                            task.status == DownloadStatus.QUEUED -> null
                            paused -> downloadProgressFraction(task) ?: 0f
                            else -> downloadProgressFraction(task)
                        }
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            progress = fraction,
                        )
                        if (task.progressBytes > 0L || task.totalBytes > 0L) {
                            Spacer(Modifier.height(4.dp))
                            val done = Formatter.formatShortFileSize(context, task.progressBytes)
                            val total = if (task.totalBytes > 0L) {
                                Formatter.formatShortFileSize(context, task.totalBytes)
                            } else {
                                "?"
                            }
                            val percent = downloadProgressFraction(task)?.let { " · ${(it * 100).toInt()}%" }.orEmpty()
                            Text(
                                text = "$done / $total$percent",
                                style = ZeroTheme.typography.caption,
                                color = colors.contentMuted,
                                maxLines = 1,
                            )
                        }
                    }
                    task.status == DownloadStatus.FAILED || task.status == DownloadStatus.CANCELED -> {
                        Spacer(Modifier.height(4.dp))
                        val reason = task.errorMessage?.takeIf { it.isNotBlank() } ?: task.errorCode.orEmpty()
                        if (reason.isNotBlank()) {
                            Text(
                                text = reason,
                                style = ZeroTheme.typography.caption,
                                color = if (task.status == DownloadStatus.FAILED) colors.danger else colors.contentMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ActionPill(
                                text = stringResource(R.string.download_retry),
                                icon = MiuixIcons.Symbol.Refresh.vector(),
                                primary = false,
                                onClick = onRetry,
                            )
                            val direct = task.directUrl?.takeIf { it.isNotBlank() }
                            if (direct != null) {
                                CopyLinkButton { copyLink(context, direct) }
                            }
                        }
                    }
                    task.status == DownloadStatus.COMPLETED -> {
                        Spacer(Modifier.height(4.dp))
                        val size = if (task.totalBytes > 0L) {
                            Formatter.formatShortFileSize(context, task.totalBytes)
                        } else {
                            ""
                        }
                        val detail = listOf(size, task.fileName).filter { it.isNotBlank() }.joinToString(" · ")
                        if (detail.isNotBlank()) {
                            Text(
                                text = detail,
                                style = ZeroTheme.typography.caption,
                                color = colors.contentMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!task.savedUri.isNullOrBlank()) {
                                ActionPill(
                                    text = stringResource(R.string.download_open),
                                    icon = MiuixIcons.Symbol.Play.vector(),
                                    primary = true,
                                    onClick = onOpen,
                                )
                                ActionPill(
                                    text = stringResource(R.string.download_edit_tags),
                                    icon = MiuixIcons.Symbol.Edit.vector(),
                                    primary = false,
                                    onClick = onEditTags,
                                )
                            }
                            val direct = task.directUrl?.takeIf { it.isNotBlank() }
                            if (direct != null) {
                                CopyLinkButton { copyLink(context, direct) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact primary/secondary pill used for row actions (Open, Retry). */
@Composable
private fun ActionPill(
    text: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val colors = ZeroTheme.colors
    Row(
        modifier = Modifier
            .clip(Capsule())
            .background(if (primary) colors.accent else colors.page)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (primary) colors.onAccent else colors.content,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            style = ZeroTheme.typography.caption,
            color = if (primary) colors.onAccent else colors.content,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun CopyLinkButton(onClick: () -> Unit) {
    TextButton(
        text = stringResource(R.string.download_copy_link),
        onClick = onClick,
        variant = ButtonVariant.Secondary,
        minWidth = 0.dp,
        minHeight = 32.dp,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        textStyle = ZeroTheme.typography.caption,
    )
}

@Composable
private fun DeleteDownloadDialog(
    task: DownloadTaskEntity,
    onDismiss: () -> Unit,
    onRemoveOnly: () -> Unit,
    onRemoveWithFile: () -> Unit,
) {
    val hasFile = !task.savedUri.isNullOrBlank()
    ManagedDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.download_delete_title),
        summary = stringResource(R.string.download_delete_message),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasFile) {
                TextButton(
                    text = stringResource(R.string.download_delete_record_and_file),
                    onClick = { close(onRemoveWithFile) },
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            TextButton(
                text = stringResource(R.string.download_delete_record_only),
                onClick = { close(onRemoveOnly) },
                variant = if (hasFile) ButtonVariant.Secondary else ButtonVariant.Primary,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                text = stringResource(R.string.cancel),
                onClick = { close(onDismiss) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun copyLink(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val ok = clipboard != null && runCatching {
        clipboard.setPrimaryClip(ClipData.newPlainText("MuteSee link", url))
    }.isSuccess
    Toast.makeText(
        context,
        if (ok) R.string.download_link_copied else R.string.download_link_copy_failed,
        Toast.LENGTH_SHORT,
    ).show()
}

@Composable
private fun downloadStatusLabel(status: String): String = stringResource(
    when (status) {
        DownloadStatus.QUEUED -> R.string.download_status_queued
        DownloadStatus.DOWNLOADING -> R.string.download_status_downloading
        DownloadStatus.PAUSED -> R.string.download_status_paused
        DownloadStatus.COMPLETED -> R.string.download_status_completed
        DownloadStatus.FAILED -> R.string.download_status_failed
        DownloadStatus.CANCELED -> R.string.download_status_canceled
        else -> R.string.download_status_failed
    },
)

@StringRes
private fun downloadFilterLabelRes(filter: DownloadFilter): Int = when (filter) {
    DownloadFilter.ALL -> R.string.download_filter_all
    DownloadFilter.ACTIVE -> R.string.download_filter_active
    DownloadFilter.COMPLETED -> R.string.download_filter_completed
    DownloadFilter.FAILED -> R.string.download_filter_failed
    DownloadFilter.DEGRADED -> R.string.download_filter_degraded
}

private fun openDownload(context: Context, task: DownloadTaskEntity) {
    val saved = task.savedUri?.takeIf { it.isNotBlank() } ?: return
    val mime = downloadMimeType(task.fileName) ?: "audio/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(saved), mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Toast.makeText(context, R.string.download_open_failed, Toast.LENGTH_SHORT).show()
    }
}
