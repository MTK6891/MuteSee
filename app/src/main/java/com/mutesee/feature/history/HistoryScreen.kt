package com.mutesee.feature.history

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import com.mutesee.feature.main.dockPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mutesee.R
import com.mutesee.ZeroApp
import com.mutesee.core.vector
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.data.history.PlayHistoryEntity
import com.mutesee.feature.common.EmptyState
import com.mutesee.feature.common.SongCover
import com.mutesee.feature.main.MainTab
import com.mutesee.feature.main.mainTabIcon
import com.mutesee.feature.search.sourceShortNameRes
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.PressFeedback
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.theme.ZeroTheme
import com.zeroui.kit.motion.StateSwap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete

/** Tab 3 (历史): recently played songs, newest first; tap to play again. */
@Composable
fun HistoryScreen(
    bottomPadding: Dp,
    onPlay: (List<SongItem>, Int, String?) -> Unit,
) {
    val context = LocalContext.current
    val container = remember(context) { (context.applicationContext as ZeroApp).container }
    val repository = container.playHistoryRepository
    val entries by remember(repository) { repository.observe() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var confirmClear by remember { mutableStateOf(false) }


    ZeroPageFrame(
        title = stringResource(R.string.tab_history),
        bottomInset = bottomPadding,
    ) { padding ->
        StateSwap(
            state = entries.isEmpty(),
            modifier = Modifier.fillMaxSize(),
            label = "historyEmptySwap",
        ) { empty ->
            if (empty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(dockPadding(padding.calculateTopPadding(), padding.calculateBottomPadding())),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = mainTabIcon(MainTab.History),
                        title = stringResource(R.string.history_placeholder_title),
                        description = stringResource(R.string.history_placeholder_sub),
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
                    item(key = "history-clear") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                text = stringResource(R.string.history_clear),
                                onClick = { confirmClear = true },
                                variant = ButtonVariant.Secondary,
                                minWidth = 0.dp,
                                minHeight = 36.dp,
                            )
                        }
                    }
                    itemsIndexed(entries, key = { _, entry -> entry.id }, contentType = { _, _ -> "history-song" }) { index, entry ->
                        HistoryRow(
                            entry = entry,
                            onClick = {
                                val song = repository.decodeSong(entry) ?: SongItem(
                                    source = entry.source,
                                    rid = entry.rid,
                                    name = entry.title,
                                    artist = entry.artist,
                                    album = entry.album,
                                    pic = entry.coverUrl,
                                )
                                onPlay(listOf(song), 0, null)
                            },
                            onDelete = { repository.delete(entry.id) },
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

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.history_clear_title),
            message = stringResource(R.string.history_clear_message),
            confirmText = stringResource(R.string.history_clear),
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                repository.clear()
            },
        )
    }
}

@Composable
private fun HistoryRow(
    entry: PlayHistoryEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = sourceShortNameRes(entry.source)?.let { stringResource(it) }
        ?: SourceConfig.source(entry.source)?.name
        ?: entry.source
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(10.dp),
        pressFeedbackType = PressFeedback.Sink,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SongCover(source = entry.source, pic = entry.coverUrl, size = 52.dp, corner = 14.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = ZeroTheme.typography.body,
                    color = ZeroTheme.colors.content,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = remember(entry.artist, entry.playedAt) {
                    val time = formatPlayedAt(entry.playedAt)
                    listOf(entry.artist, time).filter { it.isNotBlank() }.joinToString(" · ")
                }
                Text(
                    text = subtitle,
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Badge(text = platform, accent = false)
                    if (entry.playCount > 1) {
                        Badge(
                            text = stringResource(R.string.history_played_count, entry.playCount),
                            accent = true,
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Delete.vector(),
                    contentDescription = stringResource(R.string.history_delete),
                    modifier = Modifier.size(17.dp),
                    tint = ZeroTheme.colors.contentMuted,
                )
            }
        }
    }
}

private val playedAtFormatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

private fun formatPlayedAt(timeMs: Long): String =
    runCatching { playedAtFormatter.format(Date(timeMs)) }.getOrDefault("")
