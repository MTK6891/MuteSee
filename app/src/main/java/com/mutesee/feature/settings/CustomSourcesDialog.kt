package com.mutesee.feature.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mutesee.R
import com.mutesee.core.source.custom.CustomSourceIssue
import com.mutesee.data.source.CustomSourceEntity
import com.mutesee.data.source.CustomSourceImportOutcome
import com.mutesee.data.source.CustomSourceRepository
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Switch
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.components.WindowDialog
import com.zeroui.kit.theme.ZeroTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface PickedJsonFile {
    data class Ok(val text: String) : PickedJsonFile
    data object TooLarge : PickedJsonFile
    data object Failed : PickedJsonFile
}

private suspend fun readJsonFile(context: Context, uri: Uri): PickedJsonFile =
    withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: return@withContext PickedJsonFile.Failed
            val bytes = stream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > CustomSourceRepository.MAX_FILE_BYTES) return@withContext PickedJsonFile.TooLarge
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            PickedJsonFile.Ok(String(bytes, Charsets.UTF_8))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            PickedJsonFile.Failed
        }
    }

@StringRes
private fun customIssueRes(code: String): Int = when (code) {
    "INVALID_JSON" -> R.string.custom_err_INVALID_JSON
    "ROOT_NOT_OBJECT" -> R.string.custom_err_ROOT_NOT_OBJECT
    "UNSUPPORTED_SCHEMA" -> R.string.custom_err_UNSUPPORTED_SCHEMA
    "UNKNOWN_FIELD" -> R.string.custom_err_UNKNOWN_FIELD
    "MISSING_FIELD" -> R.string.custom_err_MISSING_FIELD
    "INVALID_TYPE" -> R.string.custom_err_INVALID_TYPE
    "INVALID_ID" -> R.string.custom_err_INVALID_ID
    "INVALID_NAME" -> R.string.custom_err_INVALID_NAME
    "INVALID_URL" -> R.string.custom_err_INVALID_URL
    "INVALID_METHOD" -> R.string.custom_err_INVALID_METHOD
    "INVALID_LEVELS" -> R.string.custom_err_INVALID_LEVELS
    "UNKNOWN_PLACEHOLDER" -> R.string.custom_err_UNKNOWN_PLACEHOLDER
    "MISSING_KEYWORD_PLACEHOLDER" -> R.string.custom_err_MISSING_KEYWORD_PLACEHOLDER
    "MISSING_RID_PLACEHOLDER" -> R.string.custom_err_MISSING_RID_PLACEHOLDER
    "INVALID_PATH" -> R.string.custom_err_INVALID_PATH
    "BODY_NOT_ALLOWED" -> R.string.custom_err_BODY_NOT_ALLOWED
    "INVALID_HEADER" -> R.string.custom_err_INVALID_HEADER
    "TOO_LARGE" -> R.string.custom_err_TOO_LARGE
    else -> R.string.custom_err_GENERIC
}

private val ISSUE_CODES_WITH_ARG = setOf(
    "UNKNOWN_FIELD", "MISSING_FIELD", "INVALID_TYPE", "INVALID_ID", "INVALID_URL", "INVALID_METHOD",
    "INVALID_LEVELS", "UNKNOWN_PLACEHOLDER", "INVALID_PATH", "BODY_NOT_ALLOWED", "INVALID_HEADER", "TOO_LARGE",
)

/** Human-readable, localized text for one validation issue. */
@Composable
private fun customIssueText(issue: CustomSourceIssue): String {
    val res = customIssueRes(issue.code)
    if (issue.code !in ISSUE_CODES_WITH_ARG) return stringResource(res)
    val arg = listOf(issue.detail, issue.path)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
    return stringResource(res, arg)
}

/**
 * "自定义音源" manager: lists imported sources with an enable switch, accepts a pasted or
 * picked JSON config and shows every validation problem until the config is valid.
 */
@Composable
fun CustomSourcesDialog(
    repository: CustomSourceRepository,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources by remember(repository) { repository.observe() }.collectAsState(initial = emptyList())
    var importing by remember { mutableStateOf(false) }
    var inputState by remember { mutableStateOf(TextFieldState("")) }
    var issues by remember { mutableStateOf<List<CustomSourceIssue>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<CustomSourceEntity?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val picked = readJsonFile(context, uri)) {
                is PickedJsonFile.Ok -> {
                    inputState = TextFieldState(picked.text)
                    issues = emptyList()
                    importing = true
                }
                PickedJsonFile.TooLarge ->
                    Toast.makeText(context, R.string.custom_file_too_large, Toast.LENGTH_SHORT).show()
                PickedJsonFile.Failed ->
                    Toast.makeText(context, R.string.custom_file_unreadable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val target = deleteTarget
    val title = when {
        target != null -> stringResource(R.string.custom_delete_title)
        importing -> stringResource(R.string.custom_import_title)
        else -> stringResource(R.string.custom_sources_title)
    }
    WindowDialog(
        show = true,
        title = title,
        onDismissRequest = {
            when {
                target != null -> deleteTarget = null
                importing -> importing = false
                else -> onDismiss()
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                target != null -> {
                    Text(
                        text = stringResource(R.string.custom_delete_message, target.name),
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.contentMuted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = { deleteTarget = null },
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.playlist_delete),
                            onClick = {
                                val id = target.id
                                deleteTarget = null
                                scope.launch {
                                    withContext(Dispatchers.IO) { repository.delete(id) }
                                    Toast.makeText(context, R.string.custom_deleted, Toast.LENGTH_SHORT).show()
                                }
                            },
                            variant = ButtonVariant.Primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                importing -> {
                    Text(
                        text = stringResource(R.string.custom_import_hint),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                    )
                    if (issues.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.custom_import_invalid, issues.size),
                            style = ZeroTheme.typography.caption,
                            color = ZeroTheme.colors.danger,
                        )
                        Spacer(Modifier.height(4.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 96.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            issues.forEach { issue ->
                                Text(
                                    text = "· ${customIssueText(issue)}",
                                    style = ZeroTheme.typography.caption,
                                    color = ZeroTheme.colors.danger,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        state = inputState,
                        label = stringResource(R.string.custom_import_label),
                        useLabelAsPlaceholder = true,
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 9),
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = {
                                importing = false
                                issues = emptyList()
                            },
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.custom_import_action),
                            onClick = {
                                val text = inputState.text.toString()
                                busy = true
                                scope.launch {
                                    val outcome = withContext(Dispatchers.IO) { repository.import(text) }
                                    busy = false
                                    when (outcome) {
                                        is CustomSourceImportOutcome.Invalid -> issues = outcome.issues
                                        is CustomSourceImportOutcome.Imported -> {
                                            issues = emptyList()
                                            importing = false
                                            inputState = TextFieldState("")
                                            Toast.makeText(
                                                context,
                                                context.getString(
                                                    if (outcome.replaced) R.string.custom_import_replaced
                                                    else R.string.custom_import_done,
                                                    outcome.name,
                                                ),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                }
                            },
                            enabled = !busy && inputState.text.isNotBlank(),
                            variant = ButtonVariant.Primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = stringResource(R.string.custom_import_pick_file),
                        onClick = { picker.launch(arrayOf("*/*")) },
                        enabled = !busy,
                        variant = ButtonVariant.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                sources.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.custom_sources_empty),
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.contentMuted,
                    )
                    Spacer(Modifier.height(16.dp))
                    TextButton(
                        text = stringResource(R.string.custom_import_new),
                        onClick = {
                            issues = emptyList()
                            importing = true
                        },
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sources.forEach { item ->
                            CustomSourceRow(
                                item = item,
                                onToggle = { enabled ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { repository.setEnabled(item.id, enabled) }
                                    }
                                },
                                onDelete = { deleteTarget = item },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        text = stringResource(R.string.custom_import_new),
                        onClick = {
                            issues = emptyList()
                            importing = true
                        },
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomSourceRow(
    item: CustomSourceEntity,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ZeroTheme.colors.page)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = ZeroTheme.typography.title,
                    color = ZeroTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.id,
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Badge(
                text = stringResource(
                    if (item.enabled) R.string.custom_status_enabled else R.string.custom_status_disabled,
                ),
                accent = item.enabled,
            )
            Spacer(Modifier.width(8.dp))
            Switch(checked = item.enabled, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            DialogAction(
                text = stringResource(R.string.playlist_delete),
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun DialogAction(
    text: String,
    onClick: () -> Unit,
) {
    TextButton(
        text = text,
        onClick = onClick,
        containerColor = ZeroTheme.colors.page,
        contentColor = ZeroTheme.colors.content,
        minWidth = 64.dp,
        minHeight = 32.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        textStyle = ZeroTheme.typography.label.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    )
}
