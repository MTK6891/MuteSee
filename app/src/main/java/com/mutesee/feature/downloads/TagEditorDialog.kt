package com.mutesee.feature.downloads

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.mutesee.data.download.EditableTags
import com.mutesee.data.download.TagEditor
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.components.WindowDialog
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dialog that reads, edits and writes back the tags embedded in a downloaded file. */
@Composable
internal fun TagEditorDialog(task: com.mutesee.data.download.DownloadTaskEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri = remember(task.savedUri) { task.savedUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) } }
    val extension = remember(task.fileName) {
        task.fileName.substringAfterLast('.', "mp3").takeIf { it.length <= 6 } ?: "mp3"
    }
    var loaded by remember { mutableStateOf<EditableTags?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        if (uri == null) {
            loading = false
            return@LaunchedEffect
        }
        val result = withContext(Dispatchers.IO) { TagEditor.read(context, uri, extension) }
        loaded = result.getOrNull()
        loading = false
    }

    val titleField = remember { TextFieldState() }
    val artistField = remember { TextFieldState() }
    val albumField = remember { TextFieldState() }
    val albumArtistField = remember { TextFieldState() }
    val genreField = remember { TextFieldState() }
    val dateField = remember { TextFieldState() }
    val trackField = remember { TextFieldState() }
    val discField = remember { TextFieldState() }
    val composerField = remember { TextFieldState() }
    val lyricistField = remember { TextFieldState() }
    val commentField = remember { TextFieldState() }

    LaunchedEffect(loaded) {
        loaded?.let { t ->
            titleField.edit { replace(0, length, t.title) }
            artistField.edit { replace(0, length, t.artist) }
            albumField.edit { replace(0, length, t.album) }
            albumArtistField.edit { replace(0, length, t.albumArtist) }
            genreField.edit { replace(0, length, t.genre) }
            dateField.edit { replace(0, length, t.date) }
            trackField.edit { replace(0, length, t.trackNumber) }
            discField.edit { replace(0, length, t.discNumber) }
            composerField.edit { replace(0, length, t.composer) }
            lyricistField.edit { replace(0, length, t.lyricist) }
            commentField.edit { replace(0, length, t.comment) }
        }
    }

    fun fieldText(state: TextFieldState): String = state.text.toString()

    WindowDialog(
        show = true,
        title = stringResource(R.string.download_edit_tags_title),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (loading) {
                Text(
                    stringResource(R.string.download_edit_tags_loading),
                    style = ZeroTheme.typography.body,
                    color = ZeroTheme.colors.contentMuted,
                )
            } else if (uri == null || loaded == null) {
                Text(
                    stringResource(R.string.download_edit_tags_failed, stringResource(R.string.download_open_failed)),
                    style = ZeroTheme.typography.body,
                    color = ZeroTheme.colors.danger,
                )
            } else {
                Text(
                    stringResource(R.string.download_edit_tags_hint),
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                )
                Spacer(Modifier.height(10.dp))
                TagField(stringResource(R.string.playlist_name_label), titleField, busy)
                TagField(stringResource(R.string.recognize_edit_artist), artistField, busy)
                TagField(stringResource(R.string.playlist_song_count), albumField, busy)
                TagField(stringResource(R.string.download_edit_tags_album_artist), albumArtistField, busy)
                TagField(stringResource(R.string.download_edit_tags_genre), genreField, busy)
                TagField(stringResource(R.string.download_edit_tags_date), dateField, busy)
                TagField(stringResource(R.string.download_edit_tags_track), trackField, busy)
                TagField(stringResource(R.string.download_edit_tags_disc), discField, busy)
                TagField(stringResource(R.string.download_edit_tags_composer), composerField, busy)
                TagField(stringResource(R.string.download_edit_tags_lyricist), lyricistField, busy)
                TagField(stringResource(R.string.download_edit_tags_comment), commentField, busy)
            }
            Spacer(Modifier.height(14.dp))
            Row {
                TextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.height(0.dp))
                TextButton(
                    text = stringResource(R.string.action_confirm),
                    onClick = {
                        if (uri == null || busy) return@TextButton
                        val tags = EditableTags(
                            title = fieldText(titleField), artist = fieldText(artistField),
                            album = fieldText(albumField), albumArtist = fieldText(albumArtistField),
                            genre = fieldText(genreField), date = fieldText(dateField),
                            trackNumber = fieldText(trackField), discNumber = fieldText(discField),
                            composer = fieldText(composerField), lyricist = fieldText(lyricistField),
                            comment = fieldText(commentField),
                        )
                        busy = true
                        scope.launch {
                            val error = withContext(Dispatchers.IO) { TagEditor.write(context, uri, tags, extension) }
                            busy = false
                            if (error == null) {
                                Toast.makeText(context, R.string.download_edit_tags_saved, Toast.LENGTH_SHORT).show()
                                onDismiss()
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.download_edit_tags_failed, error),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                    enabled = !busy && loaded != null,
                )
            }
        }
    }
}

@Composable
private fun TagField(label: String, state: TextFieldState, enabled: Boolean) {
    TextField(
        state = state,
        label = label,
        useLabelAsPlaceholder = true,
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
}
