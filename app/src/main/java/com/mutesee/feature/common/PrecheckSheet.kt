package com.mutesee.feature.common

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.mutesee.R
import com.mutesee.core.vector
import com.mutesee.feature.recognize.PrecheckTrack
import com.mutesee.feature.recognize.PrecheckUiState
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.feature.search.sourceShortNameRes
import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.PrecheckOutcome
import com.mutesee.core.source.PrecheckState
import com.mutesee.core.source.config.SourceConfig
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.LinearProgressIndicator
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.theme.ZeroTheme
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Ok

@Composable
private fun levelName(level: String): String =
    levelLabelRes(level)?.let { stringResource(it) } ?: levelFallbackName(level)

@Composable
private fun platformName(source: String): String =
    sourceShortNameRes(source)?.let { stringResource(it) } ?: SourceConfig.source(source)?.name ?: source

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrecheckSheet(
    precheck: PrecheckUiState,
    onPickLevel: (String) -> Unit,
    onDismiss: () -> Unit,
    onDownloadAvailable: (() -> Unit)? = null,
    onDownloadAll: (() -> Unit)? = null,
) {
    val colors = ZeroTheme.colors
    ManagedBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.precheck_title, precheck.total),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.recognize_batch_quality),
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val options = listOf(LevelPolicy.AUTO_LEVEL) + LevelPolicy.BATCH_LEVELS.reversed()
                options.forEach { level ->
                    val active = level == precheck.level
                    val label = if (level == LevelPolicy.AUTO_LEVEL) {
                        stringResource(R.string.search_quality_auto)
                    } else {
                        levelName(level)
                    }
                    Row(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(if (active) colors.accent else colors.page)
                            .clickable(enabled = !active) { onPickLevel(level) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = ZeroTheme.typography.label,
                            color = if (active) colors.onAccent else colors.content,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (precheck.running) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LoadingIndicator(size = 16.dp, strokeWidth = 2.dp, color = colors.accent)
                    Text(
                        text = stringResource(
                            R.string.precheck_checking,
                            precheck.done.coerceIn(1, precheck.total.coerceAtLeast(1)),
                            precheck.total,
                        ),
                        style = ZeroTheme.typography.caption,
                        color = colors.contentMuted,
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = if (precheck.total > 0) precheck.done.toFloat() / precheck.total else null,
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            val (failed, available, pending) = remember(precheck.tracks, precheck.outcomes) {
                val failures = ArrayList<PrecheckTrack>()
                val ready = ArrayList<PrecheckTrack>()
                val waiting = ArrayList<PrecheckTrack>()
                for (track in precheck.tracks) {
                    when (precheck.outcomes[track.id]?.state) {
                        null -> waiting.add(track)
                        PrecheckState.Available -> ready.add(track)
                        else -> failures.add(track)
                    }
                }
                Triple(failures, ready, waiting)
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 250.dp)
                    .padding(vertical = 2.dp),
            ) {
                if (failed.isNotEmpty()) {
                    item {
                        SectionLabel(
                            text = stringResource(R.string.precheck_section_failed, failed.size),
                            tint = colors.danger,
                        )
                    }
                    items(failed, key = { "track:${it.id}" }, contentType = { "failed" }) { item ->
                        val outcome = precheck.outcomes[item.id]
                        if (outcome != null) PrecheckFailedRow(item, outcome)
                    }
                }
                if (available.isNotEmpty()) {
                    item {
                        SectionLabel(
                            text = stringResource(R.string.precheck_section_available, available.size),
                            tint = colors.success,
                        )
                    }
                    items(available, key = { "track:${it.id}" }, contentType = { "available" }) { item ->
                        val outcome = precheck.outcomes[item.id]
                        if (outcome != null) PrecheckAvailableRow(item, outcome)
                    }
                }
                if (pending.isNotEmpty()) {
                    if (precheck.running) {
                        item {
                            SectionLabel(
                                text = stringResource(R.string.precheck_waiting),
                                tint = colors.contentMuted,
                            )
                        }
                    }
                    items(pending, key = { "track:${it.id}" }, contentType = { "pending" }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LoadingIndicator(size = 14.dp, strokeWidth = 2.dp, color = colors.contentMuted)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = ZeroTheme.typography.body,
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOf(
                                        platformName(item.source),
                                        item.artist.ifBlank { stringResource(R.string.recognize_unknown_artist) },
                                        levelName(item.level),
                                    ).joinToString(" · "),
                                    style = ZeroTheme.typography.caption,
                                    color = colors.contentMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = stringResource(
                        R.string.precheck_action_available,
                        available.size,
                    ),
                    onClick = { onDownloadAvailable?.invoke() },
                    enabled = !precheck.running && available.isNotEmpty() && onDownloadAvailable != null,
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                    minHeight = 42.dp,
                    insideMargin = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                )
                if (failed.isNotEmpty() || precheck.running) {
                    TextButton(
                        text = stringResource(R.string.precheck_action_try_all),
                        onClick = { onDownloadAll?.invoke() },
                        enabled = !precheck.running && precheck.total > 0 && onDownloadAll != null,
                        modifier = Modifier.weight(1f),
                        minHeight = 42.dp,
                        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.precheck_next_step_note),
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, tint: Color) {
    Text(
        text = text,
        style = ZeroTheme.typography.caption,
        color = tint,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun PrecheckAvailableRow(item: PrecheckTrack, outcome: PrecheckOutcome) {
    val colors = ZeroTheme.colors
    val actual = outcome.levelActual ?: item.level
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.Ok.vector(),
            contentDescription = null,
            modifier = Modifier.size(18.dp).padding(top = 1.dp),
            tint = colors.success,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = ZeroTheme.typography.body,
                color = colors.content,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOf(
                platformName(outcome.source),
                item.artist.ifBlank { stringResource(R.string.recognize_unknown_artist) },
                levelName(actual),
            ).joinToString(" · ")
            Text(
                text = subtitle,
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                outcome.noSourceForLevel -> Text(
                    text = stringResource(R.string.precheck_no_source_degraded, levelName(actual)),
                    style = ZeroTheme.typography.caption,
                    color = colors.accent,
                    maxLines = 2,
                )
                outcome.degraded -> Text(
                    text = stringResource(R.string.precheck_degraded),
                    style = ZeroTheme.typography.caption,
                    color = colors.accent,
                    maxLines = 2,
                )
                outcome.switched -> Text(
                    text = stringResource(R.string.precheck_switched_source),
                    style = ZeroTheme.typography.caption,
                    color = colors.accent,
                    maxLines = 2,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.precheck_available),
            style = ZeroTheme.typography.caption,
            color = colors.success,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun PrecheckFailedRow(item: PrecheckTrack, outcome: PrecheckOutcome) {
    val colors = ZeroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.Error1.vector(),
            contentDescription = null,
            modifier = Modifier.size(18.dp).padding(top = 1.dp),
            tint = colors.danger,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = ZeroTheme.typography.body,
                color = colors.content,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOf(
                    platformName(item.source),
                    item.artist.ifBlank { stringResource(R.string.recognize_unknown_artist) },
                    levelName(item.level),
                ).joinToString(" · "),
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(precheckReasonRes(outcome)),
                style = ZeroTheme.typography.caption,
                color = colors.danger,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@StringRes
private fun precheckReasonRes(outcome: PrecheckOutcome): Int = when (outcome.state) {
    PrecheckState.Encrypted -> R.string.precheck_reason_encrypted
    PrecheckState.NoResource -> R.string.precheck_reason_no_resource
    PrecheckState.Available -> R.string.precheck_available
    PrecheckState.Other -> when (outcome.reasonCode) {
        "INVALID_LEVEL", "NO_AVAILABLE_LEVEL" -> R.string.precheck_reason_level
        else -> R.string.precheck_reason_other
    }
}

