package com.mutesee.feature.settings

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mutesee.R
import com.zeroui.kit.components.ArrowPreference
import com.zeroui.kit.components.DropdownPreference
import com.zeroui.kit.components.ListCard
import com.zeroui.kit.components.PreferenceIcon
import com.zeroui.kit.components.SettingIcons
import com.zeroui.kit.components.SwitchPreference

/** Download settings group shared by the settings tab and the full settings page. */
@Composable
internal fun DownloadSettingsCard(modifier: Modifier = Modifier) {
    val controller = LocalAppController.current
    val context = LocalContext.current
    var pendingSidecar by remember { mutableStateOf<String?>(null) }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        val pending = pendingSidecar
        pendingSidecar = null
        if (uri == null) {
            if (pending != null) {
                Toast.makeText(context, R.string.download_sidecar_folder_required, Toast.LENGTH_LONG).show()
            }
            return@rememberLauncherForActivityResult
        }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }.isSuccess
        if (persisted) {
            controller.setDownloadFolderUri(uri.toString())
            when (pending) {
                "lyric" -> controller.setSaveLyricFile(true)
                "cover" -> controller.setSaveCoverFile(true)
            }
            Toast.makeText(context, R.string.download_location_saved, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, R.string.download_location_permission_failed, Toast.LENGTH_SHORT).show()
        }
    }
    fun launchFolderPicker(sidecar: String?) {
        pendingSidecar = sidecar
        runCatching { folderLauncher.launch(null) }.onFailure {
            pendingSidecar = null
            Toast.makeText(context, R.string.download_location_pick_failed, Toast.LENGTH_SHORT).show()
        }
    }
    fun toggleSidecar(kind: String, enabled: Boolean, apply: (Boolean) -> Unit) {
        if (!enabled) {
            apply(false)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || controller.downloadFolderUri.isNotBlank()) {
            apply(true)
            return
        }
        Toast.makeText(context, R.string.download_sidecar_folder_required, Toast.LENGTH_LONG).show()
        launchFolderPicker(kind)
    }
    val presets = listOf("title_artist", "artist_title")
    val presetIndex = presets.indexOf(controller.namingPreset).coerceAtLeast(0)

    ListCard(modifier) {
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_auto_downgrade),
            summary = stringResource(R.string.download_auto_downgrade_sub),
            startAction = { PreferenceIcon(SettingIcons.reset) },
            checked = controller.autoDowngrade,
            onCheckedChange = controller::setAutoDowngrade,
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_embed_lyrics),
            summary = stringResource(R.string.download_embed_lyrics_sub),
            startAction = { PreferenceIcon(SettingIcons.licenses) },
            checked = controller.embedLyrics,
            onCheckedChange = controller::setEmbedLyrics,
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_save_lyric_file),
            summary = stringResource(R.string.download_save_lyric_file_sub),
            startAction = { PreferenceIcon(SettingIcons.importData) },
            checked = controller.saveLyricFile,
            onCheckedChange = { enabled -> toggleSidecar("lyric", enabled, controller::setSaveLyricFile) },
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_lyrics_translation),
            summary = stringResource(R.string.download_lyrics_translation_sub),
            startAction = { PreferenceIcon(SettingIcons.translate) },
            checked = controller.lyricsWithTranslation,
            onCheckedChange = controller::setLyricsWithTranslation,
        )
        val lyricFormats = listOf("plain", "verbatim")
        val lyricFormatIndex = lyricFormats.indexOf(controller.lyricFormat).coerceAtLeast(0)
        DropdownPreference(
            title = stringResource(R.string.download_lyric_format),
            summary = stringResource(R.string.download_lyric_format_sub),
            startAction = { PreferenceIcon(SettingIcons.licenses) },
            items = listOf(
                stringResource(R.string.download_lyric_format_plain),
                stringResource(R.string.download_lyric_format_verbatim),
            ),
            selectedIndex = lyricFormatIndex,
            onSelectedIndexChange = { index -> controller.setLyricFormat(lyricFormats[index]) },
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_enrich_tags),
            summary = stringResource(R.string.download_enrich_tags_sub),
            startAction = { PreferenceIcon(SettingIcons.licenses) },
            checked = controller.enrichTags,
            onCheckedChange = controller::setEnrichTags,
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_embed_cover),
            summary = stringResource(R.string.download_embed_cover_sub),
            startAction = { PreferenceIcon(SettingIcons.homeBackground) },
            checked = controller.embedCover,
            onCheckedChange = controller::setEmbedCover,
        )
        val coverQualities = listOf("500", "800", "1200", "original")
        val coverQualityIndex = coverQualities.indexOf(controller.coverQuality).coerceAtLeast(0)
        DropdownPreference(
            title = stringResource(R.string.download_cover_quality),
            summary = stringResource(R.string.download_cover_quality_sub),
            startAction = { PreferenceIcon(SettingIcons.homeBackground) },
            items = listOf(
                stringResource(R.string.download_cover_quality_500),
                stringResource(R.string.download_cover_quality_800),
                stringResource(R.string.download_cover_quality_1200),
                stringResource(R.string.download_cover_quality_original),
            ),
            selectedIndex = coverQualityIndex,
            onSelectedIndexChange = { index -> controller.setCoverQuality(coverQualities[index]) },
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_save_cover_file),
            summary = stringResource(R.string.download_save_cover_file_sub),
            startAction = { PreferenceIcon(SettingIcons.homeBackground) },
            checked = controller.saveCoverFile,
            onCheckedChange = { enabled -> toggleSidecar("cover", enabled, controller::setSaveCoverFile) },
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_save_direct_url),
            summary = stringResource(R.string.download_save_direct_url_sub),
            startAction = { PreferenceIcon(SettingIcons.share) },
            checked = controller.saveDirectUrl,
            onCheckedChange = controller::setSaveDirectUrl,
        )
        SwitchPreference(
            windowed = true,
            title = stringResource(R.string.download_overwrite),
            summary = stringResource(R.string.download_overwrite_sub),
            startAction = { PreferenceIcon(SettingIcons.reset) },
            checked = controller.overwriteExisting,
            onCheckedChange = controller::setOverwriteExisting,
        )
        DropdownPreference(
            title = stringResource(R.string.download_naming),
            summary = stringResource(R.string.download_naming_sub),
            startAction = { PreferenceIcon(SettingIcons.homeTitle) },
            items = listOf(
                stringResource(R.string.download_naming_title_artist),
                stringResource(R.string.download_naming_artist_title),
            ),
            selectedIndex = presetIndex,
            onSelectedIndexChange = { index -> controller.setNamingPreset(presets[index]) },
        )
        ArrowPreference(
            title = stringResource(R.string.download_location),
            summary = stringResource(
                if (controller.downloadFolderUri.isBlank()) {
                    R.string.download_location_default
                } else {
                    R.string.download_location_custom
                },
            ),
            startAction = { PreferenceIcon(SettingIcons.importData) },
            onClick = { launchFolderPicker(null) },
        )
        if (controller.downloadFolderUri.isNotBlank()) {
            ArrowPreference(
                title = stringResource(R.string.download_location_reset),
                startAction = { PreferenceIcon(SettingIcons.reset) },
                onClick = {
                    controller.setDownloadFolderUri("")
                    Toast.makeText(
                        context,
                        R.string.download_location_reset_done,
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
    }
}
