package com.mutesee.feature.settings

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mutesee.R
import com.mutesee.core.source.config.GatewayConfigIssue
import com.mutesee.core.source.config.GatewayConfigParser
import com.mutesee.data.source.GatewayConfigImportOutcome
import com.mutesee.data.source.GatewayConfigRepository
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.components.WindowDialog
import com.zeroui.kit.theme.ZeroTheme
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@StringRes
private fun gatewayIssueRes(code: String): Int = when (code) {
    "INVALID_JSON" -> R.string.gateway_err_INVALID_JSON
    "ROOT_NOT_OBJECT" -> R.string.gateway_err_ROOT_NOT_OBJECT
    "UNSUPPORTED_SCHEMA" -> R.string.gateway_err_UNSUPPORTED_SCHEMA
    "UNKNOWN_FIELD" -> R.string.gateway_err_UNKNOWN_FIELD
    "MISSING_FIELD" -> R.string.gateway_err_MISSING_FIELD
    "INVALID_TYPE" -> R.string.gateway_err_INVALID_TYPE
    "INVALID_URL" -> R.string.gateway_err_INVALID_URL
    "TOO_LARGE" -> R.string.gateway_err_TOO_LARGE
    "WRONG_KIND" -> R.string.gateway_err_WRONG_KIND
    "UNKNOWN_KEY" -> R.string.gateway_err_UNKNOWN_KEY
    "INVALID_IV" -> R.string.gateway_err_INVALID_IV
    "INVALID_DATA" -> R.string.gateway_err_INVALID_DATA
    "DECRYPT_FAILED" -> R.string.gateway_err_DECRYPT_FAILED
    else -> R.string.gateway_err_GENERIC
}

private val GATEWAY_ISSUE_CODES_WITH_ARG = setOf(
    "UNKNOWN_FIELD", "MISSING_FIELD", "INVALID_TYPE", "INVALID_URL", "TOO_LARGE", "WRONG_KIND", "UNKNOWN_KEY",
)

@Composable
private fun gatewayIssueText(issue: GatewayConfigIssue): String {
    val res = gatewayIssueRes(issue.code)
    if (issue.code !in GATEWAY_ISSUE_CODES_WITH_ARG) return stringResource(res)
    val arg = listOf(issue.detail, issue.path)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" · ")
    return stringResource(res, arg)
}

private sealed interface PickedGatewayFile {
    data class Ok(val text: String) : PickedGatewayFile
    data object TooLarge : PickedGatewayFile
    data object Failed : PickedGatewayFile
}

private suspend fun readGatewayFile(context: Context, uri: Uri): PickedGatewayFile =
    withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: return@withContext PickedGatewayFile.Failed
            val bytes = stream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > GatewayConfigParser.MAX_JSON_CHARS) return@withContext PickedGatewayFile.TooLarge
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            PickedGatewayFile.Ok(String(bytes, Charsets.UTF_8))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            PickedGatewayFile.Failed
        }
    }

/**
 * "内置音源网关" manager: shows whether an encrypted gateway config is active, lets the
 * user paste or pick a config JSON, and can clear the stored config. Importing a new file
 * replaces the previous one as a whole and takes effect immediately.
 */
@Composable
fun GatewayConfigDialog(
    repository: GatewayConfigRepository,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember(repository) { mutableStateOf(repository.current()) }
    var importing by remember { mutableStateOf(false) }
    var inputState by remember { mutableStateOf(TextFieldState("")) }
    var issues by remember { mutableStateOf<List<GatewayConfigIssue>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val picked = readGatewayFile(context, uri)) {
                is PickedGatewayFile.Ok -> {
                    inputState = TextFieldState(picked.text)
                    issues = emptyList()
                }
                PickedGatewayFile.TooLarge ->
                    Toast.makeText(context, R.string.gateway_file_too_large, Toast.LENGTH_SHORT).show()
                PickedGatewayFile.Failed ->
                    Toast.makeText(context, R.string.custom_file_unreadable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val title = when {
        confirmClear -> stringResource(R.string.gateway_clear_title)
        importing -> stringResource(R.string.gateway_import_title)
        else -> stringResource(R.string.gateway_title)
    }
    WindowDialog(
        show = true,
        title = title,
        onDismissRequest = {
            when {
                confirmClear -> confirmClear = false
                importing -> importing = false
                else -> onDismiss()
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                confirmClear -> {
                    Text(
                        text = stringResource(R.string.gateway_clear_message),
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.contentMuted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = { confirmClear = false },
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.gateway_clear_action),
                            onClick = {
                                confirmClear = false
                                scope.launch {
                                    withContext(Dispatchers.IO) { repository.clear() }
                                    config = repository.current()
                                    Toast.makeText(context, R.string.gateway_cleared, Toast.LENGTH_SHORT).show()
                                }
                            },
                            variant = ButtonVariant.Primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                importing -> {
                    Text(
                        text = stringResource(R.string.gateway_import_hint),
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
                                    text = "· ${gatewayIssueText(issue)}",
                                    style = ZeroTheme.typography.caption,
                                    color = ZeroTheme.colors.danger,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        state = inputState,
                        label = stringResource(R.string.gateway_import_label),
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
                                        is GatewayConfigImportOutcome.Invalid -> issues = outcome.issues
                                        is GatewayConfigImportOutcome.Imported -> {
                                            issues = emptyList()
                                            importing = false
                                            inputState = TextFieldState("")
                                            config = outcome.config
                                            Toast.makeText(
                                                context,
                                                context.getString(
                                                    if (outcome.replaced) R.string.gateway_import_replaced
                                                    else R.string.gateway_import_done,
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
                else -> {
                    Text(
                        text = if (config.gatewayReady) {
                            stringResource(R.string.gateway_status_configured, config.kid)
                        } else {
                            stringResource(R.string.gateway_status_unconfigured)
                        },
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.contentMuted,
                    )
                    if (config.gatewayReady) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                R.string.gateway_status_detail,
                                config.baseUrls.size,
                                stringResource(
                                    if (config.txProxyBaseUrl.isNotBlank() || config.qsProxyBaseUrl.isNotBlank()) {
                                        R.string.gateway_status_set
                                    } else {
                                        R.string.gateway_status_unset
                                    },
                                ),
                                stringResource(
                                    if (config.mgSignSalt.isNotBlank()) R.string.gateway_status_set else R.string.gateway_status_unset,
                                ),
                            ),
                            style = ZeroTheme.typography.caption,
                            color = ZeroTheme.colors.contentMuted,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    TextButton(
                        text = stringResource(R.string.gateway_import_new),
                        onClick = {
                            issues = emptyList()
                            importing = true
                        },
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (config.gatewayReady) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            text = stringResource(R.string.gateway_clear_action),
                            onClick = { confirmClear = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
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
