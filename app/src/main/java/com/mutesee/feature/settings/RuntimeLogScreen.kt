package com.mutesee.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.mutesee.R
import com.mutesee.data.AppLogger
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.ConfirmDialog
import com.zeroui.kit.components.SectionTitle
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.theme.ZeroTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Viewer for the in-app runtime log with copy, export and clear actions. */
@Composable
fun RuntimeLogPage(pad: PaddingValues) {
    val context = LocalContext.current
    var lines by remember { mutableStateOf(AppLogger.snapshot()) }
    var confirmClear by remember { mutableStateOf(false) }
    val monoStyle = ZeroTheme.typography.body.copy(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    )

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pad,
    ) {
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.runtime_log_count, lines.size),
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.runtime_log_hint),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            text = stringResource(R.string.runtime_log_copy),
                            onClick = {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                val text = AppLogger.clipboardText()
                                if (clipboard == null || text.isBlank()) {
                                    toast(context.getString(R.string.runtime_log_copy_failed))
                                } else {
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText(
                                            context.getString(R.string.runtime_log_title),
                                            text,
                                        ),
                                    )
                                    toast(context.getString(R.string.runtime_log_copied))
                                }
                            },
                            enabled = lines.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.runtime_log_export),
                            onClick = {
                                val file = AppLogger.exportFile(context)
                                if (file == null) {
                                    toast(context.getString(R.string.runtime_log_export_failed))
                                    return@TextButton
                                }
                                runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, file.name)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(
                                            send,
                                            context.getString(R.string.runtime_log_share_title),
                                        ),
                                    )
                                }.onFailure {
                                    toast(context.getString(R.string.runtime_log_export_failed))
                                }
                            },
                            variant = ButtonVariant.Primary,
                            enabled = lines.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.runtime_log_clear),
                            onClick = { confirmClear = true },
                            enabled = lines.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (lines.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
                ) {
                    Text(
                        text = stringResource(R.string.runtime_log_empty),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                    )
                }
            }
        } else {
            item {
                SectionTitle(stringResource(R.string.runtime_log_entries))
            }
            itemsIndexed(lines) { _, line ->
                Text(
                    text = line,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    color = if (line.contains(" E/")) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    style = monoStyle,
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.runtime_log_clear_title),
            message = stringResource(R.string.runtime_log_clear_message),
            confirmText = stringResource(R.string.runtime_log_clear),
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                AppLogger.clear()
                lines = AppLogger.snapshot()
                toast(context.getString(R.string.runtime_log_clear_done))
            },
        )
    }
}
