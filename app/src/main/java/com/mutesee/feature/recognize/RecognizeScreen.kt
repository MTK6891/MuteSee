package com.mutesee.feature.recognize

import com.mutesee.feature.main.dockPadding
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.mutesee.R
import com.mutesee.ZeroApp
import com.mutesee.core.vector
import com.mutesee.data.playlist.PLAYLIST_PLATFORM_TEXT
import com.mutesee.data.playlist.SavedPlaylistEntity
import com.mutesee.data.recognize.TrackEntity
import com.mutesee.feature.common.EmptyState
import com.mutesee.feature.common.PrecheckSheet
import com.mutesee.feature.common.SongCover
import com.mutesee.feature.main.MainTab
import com.mutesee.feature.main.mainTabIcon
import com.mutesee.feature.player.PlaybackStatus
import com.mutesee.feature.player.formatTime
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.feature.search.sourceShortNameRes
import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.PrecheckOutcome
import com.mutesee.core.source.PrecheckState
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.imports.ImportFailure
import com.mutesee.core.source.imports.ImportKind
import com.mutesee.core.source.imports.LinkParsing
import com.zeroui.kit.components.Badge
import com.zeroui.kit.components.Button
import com.zeroui.kit.components.ButtonVariant
import com.zeroui.kit.components.Card
import com.zeroui.kit.components.CardSlice
import com.zeroui.kit.components.Checkbox
import com.zeroui.kit.components.DialogButtons
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LinearProgressIndicator
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.ManagedBottomSheet
import com.zeroui.kit.components.ManagedDialog
import com.zeroui.kit.components.SlicePosition
import com.zeroui.kit.components.Text
import com.zeroui.kit.components.TextButton
import com.zeroui.kit.components.TextField
import com.zeroui.kit.components.WindowDialog
import com.zeroui.kit.components.ZeroPageFrame
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.motion.StateSwap
import com.zeroui.kit.motion.ZeroMotion
import com.zeroui.kit.theme.ZeroTheme
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Paste
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.ScreenCapture

/** In-tab pages of the recognise screen. [order] drives the forward/back transition. */
private sealed interface RecognizePage {
    val order: Int

    data class Main(val state: RecognizeUiState) : RecognizePage {
        override val order = 0
    }

    data class Playlists(
        val items: List<SavedPlaylistEntity>,
        val refreshing: Set<String>,
    ) : RecognizePage {
        override val order = 1
    }

    data class Detail(
        val playlist: OpenedPlaylist,
        val state: RecognizeUiState,
    ) : RecognizePage {
        override val order = 2
    }
}

private fun playlistSharedKey(id: String) = "playlist_card_$id"

/** Tab 1 (识歌): pick or capture a screenshot, recognize its songs, match, edit and pre-check. */
@Composable
fun RecognizeScreen(
    controller: RecognizeController,
    bottomPadding: Dp,
) {
    val context = LocalContext.current
    val state by controller.state
    val snackbar = remember { SnackbarHostState() }
    val container = remember(context) { (context.applicationContext as ZeroApp).container }
    val preview = remember(container) {
        ChorusPreviewController(context.applicationContext, container.sourceEngine)
    }
    DisposableEffect(preview) {
        onDispose { preview.release() }
    }
    var editing by remember { mutableStateOf<TrackEntity?>(null) }
    var qualityTarget by remember { mutableStateOf<QualityTarget?>(null) }
    var candidateTrackId by remember { mutableStateOf<String?>(null) }
    var showOverlayPrompt by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val openedPlaylist = state.openedPlaylist
    BackHandler(enabled = openedPlaylist != null) { controller.closePlaylistDetail() }
    BackHandler(enabled = openedPlaylist == null && state.savedPlaylistsOpen) {
        controller.closeSavedPlaylists()
    }
    LaunchedEffect(openedPlaylist?.id) {
        if (openedPlaylist != null) listState.scrollToItem(0)
    }

    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) controller.recognizeUri(uri)
    }
    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val activity = context.findActivity()
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    ScreenCaptureService.overlayIntent(context, result.resultCode, data),
                )
            }.onSuccess {
                // Step aside so the user lands on the app whose screen they want to capture.
                activity?.moveTaskToBack(true)
            }.onFailure { controller.showNotice(RecognizeNotice.CaptureFailed) }
        } else {
            controller.showNotice(RecognizeNotice.CaptureDenied)
        }
    }
    val startProjectionConsent = {
        val manager =
            context.getSystemService(android.media.projection.MediaProjectionManager::class.java)
        val intent = runCatching { manager?.createScreenCaptureIntent() }.getOrNull()
        if (intent != null) {
            captureLauncher.launch(intent)
        } else {
            controller.showNotice(RecognizeNotice.CaptureFailed)
        }
    }
    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (Settings.canDrawOverlays(context)) {
            startProjectionConsent()
        } else {
            controller.showNotice(RecognizeNotice.OverlayDenied)
        }
    }
    val uiScope = rememberCoroutineScope()
    val playlistFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            uiScope.launch {
                when (val picked = readPlaylistFile(context, uri)) {
                    is PickedPlaylistFile.Ok -> controller.openImportDialog(
                        initialText = picked.text,
                        autoStart = true,
                        fileName = picked.name,
                    )
                    PickedPlaylistFile.TooLarge ->
                        Toast.makeText(context, R.string.playlist_file_too_large, Toast.LENGTH_SHORT).show()
                    PickedPlaylistFile.Failed ->
                        Toast.makeText(context, R.string.playlist_file_unreadable, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        snackbar.showSnackbar(context.getString(noticeMessageRes(notice)))
        controller.consumeNotice()
    }
    LaunchedEffect(preview.errorVersion) {
        if (preview.errorVersion > 0) {
            snackbar.showSnackbar(context.getString(R.string.recognize_preview_failed))
        }
    }
    // If the clip that is auditioning gets removed (individually or in bulk), stop it too.
    LaunchedEffect(state.tracks) {
        val active = preview.activeTrackId ?: return@LaunchedEffect
        if (state.tracks.none { it.id == active }) preview.stop()
    }

    val pickImage = {
        pickLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }
    val captureScreen = {
        if (Settings.canDrawOverlays(context)) {
            startProjectionConsent()
        } else {
            showOverlayPrompt = true
        }
    }
    val pasteImage = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val uri = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.uri
        if (uri != null) {
            controller.recognizeUri(uri)
        } else {
            controller.showNotice(RecognizeNotice.NoImageInClipboard)
        }
    }
    val openImportFromClipboard = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        val initial = if (LinkParsing.looksSupported(text)) text else ""
        controller.openImportDialog(initialText = initial, autoStart = initial.isNotEmpty())
    }
    val previewTrack: (TrackEntity) -> Unit = { track ->
        val mainPlayer = container.playerController
        val mainStatus = mainPlayer.status
        if (mainStatus is PlaybackStatus.Playing || mainStatus is PlaybackStatus.Buffering) {
            mainPlayer.togglePlayPause()
        }
        preview.toggle(track)
    }

    val savedPlaylists by controller.savedPlaylistList
    val page = when {
        openedPlaylist != null -> RecognizePage.Detail(openedPlaylist, state)
        state.savedPlaylistsOpen -> RecognizePage.Playlists(savedPlaylists, state.refreshingPlaylistIds)
        else -> RecognizePage.Main(state)
    }
    val pageHeader: (@Composable () -> Unit)? = if (page is RecognizePage.Main) {
        {
            // R16 (pick / capture / paste) plus playlist / import live inside the glass header,
            // so the top blur extends from the status bar down to the bottom of these buttons.
            InputActions(
                enabled = !state.busy,
                onPick = pickImage,
                onCapture = captureScreen,
                onPaste = pasteImage,
                onPlaylists = { if (!state.busy) controller.openSavedPlaylists() },
                onImport = { if (!state.busy) openImportFromClipboard() },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
            )
        }
    } else null
    val pageTitle = when (page) {
        // The detail page carries the playlist title in its own hero card, which grows out
        // of the tapped row; the bar keeps only the back button so the title is not doubled.
        is RecognizePage.Detail -> ""
        is RecognizePage.Playlists -> stringResource(R.string.playlist_dialog_title)
        is RecognizePage.Main -> stringResource(R.string.tab_recognize)
    }
    val pageBack: (() -> Unit)? = when (page) {
        is RecognizePage.Detail -> controller::closePlaylistDetail
        is RecognizePage.Playlists -> controller::closeSavedPlaylists
        is RecognizePage.Main -> null
    }
    val reducedMotion = LocalReducedMotion.current
    ZeroPageFrame(
        title = pageTitle,
        onBack = pageBack,
        bottomInset = bottomPadding,
        snackbarHost = {
            SnackbarHost(snackbar, modifier = Modifier.padding(dockPadding(bottom = bottomPadding)))
        },
        header = pageHeader,
    ) { padding ->
        val topInset = padding.calculateTopPadding()
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            val shared = this
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxSize(),
                contentKey = { it.order },
                transitionSpec = {
                    val sharedElement = (initialState is RecognizePage.Playlists && targetState is RecognizePage.Detail) ||
                        (initialState is RecognizePage.Detail && targetState is RecognizePage.Playlists)
                    if (reducedMotion) {
                        fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                    } else if (sharedElement) {
                        // The tapped playlist card itself travels between the two pages, so the
                        // pages only dissolve around it; sliding as well would fight the card.
                        fadeIn(tween(220, delayMillis = 40, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(160, easing = FastOutSlowInEasing))
                    } else {
                        val forward = targetState.order > initialState.order
                        val direction = if (forward) 1f else -1f
                        val enter = fadeIn(tween(260, delayMillis = 50)) +
                            slideInHorizontally(
                                tween(360, easing = FastOutSlowInEasing),
                            ) { width -> (direction * width / 12f).toInt() }
                        val exit = fadeOut(tween(190, delayMillis = 10)) +
                            scaleOut(tween(280, easing = FastOutSlowInEasing), targetScale = 0.975f)
                        (enter togetherWith exit).using(SizeTransform(clip = false))
                    }
                },
                label = "recognizePages",
            ) { current ->
                val visibility = this
                when (current) {
                    is RecognizePage.Main -> MainPageContent(
                        state = current.state,
                        listState = listState,
                        topInset = topInset,
                        bottomPadding = bottomPadding,
                        controller = controller,
                        preview = preview,
                        onEdit = { editing = it },
                        onPickQuality = { qualityTarget = QualityTarget.Track(it.id) },
                        onCandidates = { candidateTrackId = it.id },
                        onPreview = previewTrack,
                    )
                    is RecognizePage.Playlists -> PlaylistsContent(
                        playlists = current.items,
                        refreshingIds = current.refreshing,
                        padding = padding,
                        shared = shared,
                        visibility = visibility,
                        onOpen = controller::openSavedPlaylist,
                        onRefresh = controller::refreshSavedPlaylist,
                        onRename = controller::renameSavedPlaylist,
                        onDelete = controller::deleteSavedPlaylist,
                    )
                    is RecognizePage.Detail -> DetailPageContent(
                        playlist = current.playlist,
                        state = current.state,
                        listState = listState,
                        topInset = topInset,
                        bottomPadding = bottomPadding,
                        shared = shared,
                        visibility = visibility,
                        controller = controller,
                        preview = preview,
                        onEdit = { editing = it },
                        onPickQuality = { qualityTarget = QualityTarget.Track(it.id) },
                        onCandidates = { candidateTrackId = it.id },
                        onPreview = previewTrack,
                    )
                }
            }
        }
    }

    state.importDialog?.let { dialog ->
        ImportLinkDialog(
            dialog = dialog,
            hasTracks = state.tracks.isNotEmpty(),
            onDismiss = controller::closeImportDialog,
            onParse = { text -> controller.startImport(text) },
            onPickFile = { if (!dialog.busy) playlistFileLauncher.launch(arrayOf("*/*")) },
            onApply = controller::applyImport,
            onSavePlaylist = controller::saveCurrentPreview,
        )
    }

    if (showOverlayPrompt) {
        ManagedDialog(
            onDismiss = { showOverlayPrompt = false },
            title = stringResource(R.string.recognize_overlay_permission_title),
            summary = stringResource(R.string.recognize_overlay_permission_msg),
        ) {
            DialogButtons(
                confirmText = stringResource(R.string.recognize_overlay_permission_go),
                onConfirm = {
                    showOverlayPrompt = false
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    )
                    runCatching { overlaySettingsLauncher.launch(intent) }
                        .onFailure { controller.showNotice(RecognizeNotice.OverlayDenied) }
                },
                onCancel = { showOverlayPrompt = false },
            )
        }
    }

    editing?.let { track ->
        EditTrackDialog(
            track = track,
            onDismiss = { editing = null },
            onSave = { title, artist ->
                controller.updateTrack(track.id, title, artist)
                editing = null
            },
        )
    }

    qualityTarget?.let { target ->
        when (target) {
            is QualityTarget.Track -> {
                val track = state.tracks.firstOrNull { it.id == target.trackId }
                if (track == null || track.source == null) {
                    qualityTarget = null
                } else {
                    QualityPickerDialog(
                        options = LevelPolicy.levelsHighToLow(track.source),
                        selected = track.level,
                        onPick = { level ->
                            controller.setTrackLevel(track.id, level)
                            qualityTarget = null
                        },
                        onDismiss = { qualityTarget = null },
                    )
                }
            }
        }
    }

    if (state.batchQualityDialog) {
        QualityPickerDialog(
            options = LevelPolicy.BATCH_LEVELS.reversed(),
            selected = state.batchLevel,
            onPick = { level ->
                controller.setBatchLevel(level)
                controller.closeBatchQualityDialog()
            },
            onDismiss = controller::closeBatchQualityDialog,
        )
    }

    if (state.confirmDeleteSelected) {
        ManagedDialog(
            onDismiss = controller::dismissDeleteSelected,
            title = stringResource(
                R.string.recognize_delete_selected_title,
                state.selectedIds.size,
            ),
            summary = stringResource(R.string.recognize_delete_selected_msg),
        ) {
            DialogButtons(
                confirmText = stringResource(R.string.recognize_delete_confirm),
                onConfirm = controller::deleteSelected,
                onCancel = controller::dismissDeleteSelected,
            )
        }
    }

    state.confirmDownloadDuplicates?.let { dupCount ->
        WindowDialog(
            show = true,
            title = stringResource(R.string.recognize_download_dedup_title),
            onDismissRequest = controller::dismissDownloadDuplicates,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.recognize_download_dedup_msg, dupCount),
                    style = ZeroTheme.typography.body,
                    color = ZeroTheme.colors.contentMuted,
                )
                Spacer(Modifier.height(16.dp))
                TextButton(
                    text = stringResource(R.string.recognize_download_dedup_exclude),
                    onClick = { controller.confirmDownloadDuplicates(exclude = true) },
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TextButton(
                    text = stringResource(R.string.recognize_download_dedup_keep),
                    onClick = { controller.confirmDownloadDuplicates(exclude = false) },
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TextButton(
                    text = stringResource(R.string.cancel),
                    onClick = controller::dismissDownloadDuplicates,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    candidateTrackId?.let { id ->
        val track = state.tracks.firstOrNull { it.id == id }
        if (track == null) {
            candidateTrackId = null
        } else {
            CandidateSheet(
                track = track,
                controller = controller,
                onDismiss = { candidateTrackId = null },
            )
        }
    }

    state.precheck?.let { precheck ->
        PrecheckSheet(
            precheck = precheck,
            onPickLevel = controller::setPrecheckLevel,
            onDismiss = controller::closePrecheck,
            onDownloadAvailable = { controller.requestPrecheckDownload(onlyAvailable = true) },
            onDownloadAll = { controller.requestPrecheckDownload(onlyAvailable = false) },
        )
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private sealed interface QualityTarget {
    data class Track(val trackId: String) : QualityTarget
}


@StringRes
private fun noticeMessageRes(notice: RecognizeNotice): Int = when (notice) {
    RecognizeNotice.NoImageInClipboard -> R.string.recognize_no_image_clipboard
    RecognizeNotice.CaptureDenied -> R.string.recognize_capture_denied
    RecognizeNotice.CaptureFailed -> R.string.recognize_capture_failed
    RecognizeNotice.OverlayDenied -> R.string.recognize_overlay_permission_denied
}

@Composable
private fun levelName(level: String): String =
    levelLabelRes(level)?.let { stringResource(it) } ?: levelFallbackName(level)

@Composable
private fun platformName(source: String): String =
    sourceShortNameRes(source)?.let { stringResource(it) } ?: SourceConfig.source(source)?.name ?: source

@Composable
private fun InputActions(
    enabled: Boolean,
    onPick: () -> Unit,
    onCapture: () -> Unit,
    onPaste: () -> Unit,
    onPlaylists: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionButton(
                label = stringResource(R.string.recognize_pick_image),
                icon = MiuixIcons.Symbol.Photos.vector(),
                primary = true,
                enabled = enabled,
                onClick = onPick,
                modifier = Modifier.weight(1.35f),
            )
            ActionButton(
                label = stringResource(R.string.recognize_screenshot),
                icon = MiuixIcons.Symbol.ScreenCapture.vector(),
                primary = false,
                enabled = enabled,
                onClick = onCapture,
                modifier = Modifier.weight(1f),
            )
            ActionButton(
                label = stringResource(R.string.recognize_paste),
                icon = MiuixIcons.Symbol.Paste.vector(),
                primary = false,
                enabled = enabled,
                onClick = onPaste,
                modifier = Modifier.weight(1f),
            )
        }
        // Same grid as the input row above: equal-width secondary buttons with full
        // content-color labels, so the shortcut to saved playlists and the link/file import
        // read as deliberate actions instead of small pale pills tucked under the left edge.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionButton(
                label = stringResource(R.string.recognize_my_playlists),
                icon = MiuixIcons.Symbol.Playlist.vector(),
                primary = false,
                enabled = enabled,
                onClick = onPlaylists,
                modifier = Modifier.weight(1f),
            )
            ActionButton(
                label = stringResource(R.string.recognize_import_link),
                icon = MiuixIcons.Symbol.Link.vector(),
                primary = false,
                enabled = enabled,
                onClick = onImport,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        variant = if (primary) ButtonVariant.Primary else ButtonVariant.Secondary,
        minHeight = 46.dp,
        minWidth = 0.dp,
        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = ZeroTheme.typography.body,
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PreviewCard(
    paths: List<String>,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true,
    scanning: Boolean = false,
) {
    if (paths.isEmpty()) return
    val key = paths.joinToString("|")
    var expanded by rememberSaveable(key) { mutableStateOf(initiallyExpanded) }
    val title = if (paths.size > 1) {
        stringResource(R.string.recognize_preview_count, paths.size)
    } else {
        stringResource(R.string.recognize_preview)
    }
    Card(
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Photos.vector(),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = ZeroTheme.colors.accent,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = ZeroTheme.typography.body,
                    color = ZeroTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(
                        if (expanded) R.string.recognize_collapse else R.string.recognize_expand,
                    ),
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                )
            }
            AnimatedVisibility(visible = expanded) {
                PreviewImages(paths = paths, title = title, scanning = scanning)
            }
        }
    }
}

@Composable
private fun PreviewImages(paths: List<String>, title: String, scanning: Boolean = false) {
    var viewerIndex by remember(paths) { mutableStateOf<Int?>(null) }
    if (paths.size == 1) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .height(190.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ZeroTheme.colors.page)
                .clickable { viewerIndex = 0 },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = File(paths[0]),
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            if (scanning) ScanningOverlay()
            PreviewViewChip(modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
    } else if (paths.size > 1) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(paths, key = { index, _ -> index }) { index, path ->
                Box(
                    modifier = Modifier
                        .width(112.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ZeroTheme.colors.page)
                        .clickable { viewerIndex = index },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = File(path),
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (scanning) ScanningOverlay()
                    PreviewViewChip(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
                }
            }
        }
    }
    val open = viewerIndex
    if (open != null && paths.isNotEmpty()) {
        ImageViewerDialog(
            paths = paths,
            initialIndex = open,
            onDismiss = { viewerIndex = null },
        )
    }
}

/** Small "tap to view" pill over a preview image so the viewer entry point is discoverable. */
@Composable
private fun PreviewViewChip(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.recognize_view_image),
        style = ZeroTheme.typography.caption,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        color = Color.White,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x99000000))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/**
 * Recognition pass light: a soft tinted wash and hairline sweep down the preview image while
 * OCR/matching is running, then vanish with the busy stage. The endless clock is read in the
 * draw phase, so frames redraw the canvas without recomposing, and nothing runs when reduced
 * motion is on. The sweep starts and ends fully outside the image, so the loop never jumps.
 */
@Composable
private fun BoxScope.ScanningOverlay(modifier: Modifier = Modifier) {
    if (LocalReducedMotion.current) return
    val accent = ZeroTheme.colors.accent
    val transition = rememberInfiniteTransition(label = "recognizeScan")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing)),
        label = "recognizeScanPhase",
    )
    Canvas(modifier = modifier.matchParentSize()) {
        val p = phase.value
        val band = size.height * 0.40f
        val top = -band + (size.height + band * 2f) * p
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    accent.copy(alpha = 0.10f),
                    accent.copy(alpha = 0.22f),
                ),
                startY = top,
                endY = top + band,
            ),
            topLeft = Offset(0f, top),
            size = Size(size.width, band),
        )
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    accent.copy(alpha = 0.60f),
                    accent.copy(alpha = 0.60f),
                    Color.Transparent,
                ),
            ),
            topLeft = Offset(0f, top + band - 0.7.dp.toPx()),
            size = Size(size.width, 1.4.dp.toPx()),
        )
    }
}

/**
 * R5: screenshot preview ribbon with the batch actions that used to live in the separate dock
 * capsule — selected ratio, delete-selected, quality level and download all sit on one row.
 * Tapping the thumbnail / ratio expands the original screenshot(s).
 */
@Composable
private fun BatchPreviewCard(
    paths: List<String>,
    selectedCount: Int,
    totalCount: Int,
    batchLevel: String,
    ready: Boolean,
    onDeleteSelected: () -> Unit,
    onPickLevel: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val key = paths.joinToString("|")
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    val title = if (paths.size > 1) {
        stringResource(R.string.recognize_preview_count, paths.size)
    } else {
        stringResource(R.string.recognize_preview)
    }
    val deleteTint by animateColorAsState(
        targetValue = if (selectedCount > 0) colors.content else colors.contentMuted.copy(alpha = 0.4f),
        animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
        label = "batchDeleteTint",
    )
    Card(
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (paths.isNotEmpty()) {
                                Modifier.clickable { expanded = !expanded }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (paths.isNotEmpty()) {
                        AsyncImage(
                            model = File(paths[0]),
                            contentDescription = title,
                            modifier = Modifier
                                .size(width = 38.dp, height = 30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.page),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(width = 38.dp, height = 30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.page),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Photos.vector(),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = colors.accent,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val ratio = stringResource(
                            R.string.recognize_selected_ratio,
                            selectedCount,
                            totalCount,
                        )
                        AnimatedContent(
                            targetState = ratio,
                            transitionSpec = {
                                if (reducedMotion) ZeroMotion.crossFade() else ZeroMotion.textTicker()
                            },
                            label = "selectedRatio",
                        ) { text ->
                            Text(
                                text = text,
                                style = ZeroTheme.typography.body,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (paths.isNotEmpty()) {
                            Text(
                                text = stringResource(
                                    if (expanded) R.string.recognize_collapse else R.string.recognize_expand,
                                ),
                                style = ZeroTheme.typography.caption,
                                color = colors.contentMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDeleteSelected,
                    enabled = selectedCount > 0,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Delete.vector(),
                        contentDescription = stringResource(R.string.recognize_batch_delete),
                        modifier = Modifier.size(18.dp),
                        tint = deleteTint,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.page)
                        .clickable(onClick = onPickLevel)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = levelName(batchLevel),
                        style = ZeroTheme.typography.body,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                TextButton(
                    text = stringResource(R.string.recognize_download),
                    onClick = onDownload,
                    enabled = ready,
                    variant = ButtonVariant.Primary,
                    minWidth = 52.dp,
                    minHeight = 34.dp,
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    textStyle = ZeroTheme.typography.body.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
            AnimatedVisibility(visible = expanded && paths.isNotEmpty()) {
                PreviewImages(paths = paths, title = title)
            }
        }
    }
}

@Composable
private fun BusyView(previewPaths: List<String>, bottomPadding: Dp) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(dockPadding(bottom = bottomPadding)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (previewPaths.isNotEmpty()) {
            PreviewCard(
                paths = previewPaths,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                scanning = true,
            )
        }
        Spacer(Modifier.height(if (previewPaths.isNotEmpty()) 32.dp else 120.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LoadingIndicator(
                size = 22.dp,
                color = ZeroTheme.colors.accent,
            )
            Text(
                text = if (previewPaths.size > 1) {
                    stringResource(R.string.recognize_busy_multi, previewPaths.size)
                } else {
                    stringResource(R.string.recognize_recognizing)
                },
                style = ZeroTheme.typography.body,
                color = ZeroTheme.colors.contentMuted,
            )
        }
    }
}

@Composable
private fun FailureView(
    previewPaths: List<String>,
    failure: RecognizeFailure,
    bottomPadding: Dp,
    onRetry: () -> Unit,
) {
    val messageRes = when (failure) {
        RecognizeFailure.LoadFailed -> R.string.recognize_load_failed
        RecognizeFailure.OcrFailed -> R.string.recognize_ocr_failed
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(dockPadding(bottom = bottomPadding)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (previewPaths.isNotEmpty()) {
            PreviewCard(
                paths = previewPaths,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(if (previewPaths.isNotEmpty()) 28.dp else 96.dp))
        Icon(
            imageVector = MiuixIcons.Symbol.Error1.vector(),
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = ZeroTheme.colors.danger,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.recognize_failed_title),
            style = ZeroTheme.typography.title,
            color = ZeroTheme.colors.content,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(messageRes),
            style = ZeroTheme.typography.body,
            color = ZeroTheme.colors.contentMuted,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRetry,
            variant = ButtonVariant.Primary,
            minWidth = 132.dp,
        ) {
            Text(text = stringResource(R.string.action_retry))
        }
    }
}

@Composable
private fun EmptyResultView(previewPaths: List<String>, bottomPadding: Dp, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(dockPadding(bottom = bottomPadding)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (previewPaths.isNotEmpty()) {
            PreviewCard(
                paths = previewPaths,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        EmptyState(
            icon = MiuixIcons.Symbol.Photos.vector(),
            title = stringResource(R.string.recognize_empty_title),
            description = stringResource(R.string.recognize_empty_sub),
            compact = true,
            scrollable = false,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(
            text = stringResource(R.string.action_retry),
            onClick = onRetry,
            variant = ButtonVariant.Primary,
        )
    }
}

@Composable
private fun MainPageContent(
    state: RecognizeUiState,
    listState: LazyListState,
    topInset: Dp,
    bottomPadding: Dp,
    controller: RecognizeController,
    preview: ChorusPreviewController,
    onEdit: (TrackEntity) -> Unit,
    onPickQuality: (TrackEntity) -> Unit,
    onCandidates: (TrackEntity) -> Unit,
    onPreview: (TrackEntity) -> Unit,
) {
    // Only the meaningfully different stages cross-fade; progress and track edits inside a
    // stage recompose in place so the live list never flickers while songs stream in.
    val stage = when {
        state.busy -> RecognizeStage.Busy
        state.failure != null -> RecognizeStage.Failure
        state.tracks.isNotEmpty() -> RecognizeStage.Tracks
        state.emptyResult -> RecognizeStage.Empty
        else -> RecognizeStage.Idle
    }
    Box(modifier = Modifier.fillMaxSize()) {
        StateSwap(
            state = stage,
            modifier = Modifier.fillMaxSize(),
            label = "recognizeStage",
        ) { current ->
            when (current) {
                RecognizeStage.Busy -> Box(Modifier.fillMaxSize().padding(top = topInset)) {
                    BusyView(state.previewPaths, bottomPadding)
                }
                RecognizeStage.Failure -> Box(Modifier.fillMaxSize().padding(top = topInset)) {
                    FailureView(
                        previewPaths = state.previewPaths,
                        failure = state.failure ?: RecognizeFailure.LoadFailed,
                        bottomPadding = bottomPadding,
                        onRetry = controller::retry,
                    )
                }
                RecognizeStage.Tracks -> TrackList(
                    state = state,
                    listState = listState,
                    bottomPadding = bottomPadding,
                    topPadding = topInset,
                    countTemplate = stringResource(R.string.recognize_count),
                    countValue = state.tracks.size,
                    controller = controller,
                    preview = preview,
                    onEdit = onEdit,
                    onPickQuality = onPickQuality,
                    onCandidates = onCandidates,
                    onPreview = onPreview,
                )
                RecognizeStage.Empty -> Box(Modifier.fillMaxSize().padding(top = topInset)) {
                    EmptyResultView(
                        previewPaths = state.previewPaths,
                        bottomPadding = bottomPadding,
                        onRetry = controller::retry,
                    )
                }
                RecognizeStage.Idle -> Box(
                    modifier = Modifier.fillMaxSize().padding(dockPadding(top = topInset, bottom = bottomPadding)),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = mainTabIcon(MainTab.Recognize),
                        title = stringResource(R.string.recognize_placeholder_title),
                        description = stringResource(R.string.recognize_placeholder_sub),
                        scrollable = false,
                    )
                }
            }
        }
    }
}

private enum class RecognizeStage { Busy, Failure, Tracks, Empty, Idle }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DetailPageContent(
    playlist: OpenedPlaylist,
    state: RecognizeUiState,
    listState: LazyListState,
    topInset: Dp,
    bottomPadding: Dp,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    controller: RecognizeController,
    preview: ChorusPreviewController,
    onEdit: (TrackEntity) -> Unit,
    onPickQuality: (TrackEntity) -> Unit,
    onCandidates: (TrackEntity) -> Unit,
    onPreview: (TrackEntity) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (state.tracks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(top = topInset),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = MiuixIcons.Symbol.Playlist.vector(),
                    title = stringResource(R.string.playlist_detail_empty),
                    description = "",
                    compact = true,
                    scrollable = false,
                )
            }
        } else {
            TrackList(
                state = state,
                listState = listState,
                bottomPadding = bottomPadding,
                topPadding = topInset,
                countTemplate = null,
                countValue = state.tracks.size,
                controller = controller,
                preview = preview,
                leading = {
                    with(shared) {
                        PlaylistDetailHeader(
                            playlist = playlist,
                            songCount = state.tracks.size,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .sharedBounds(
                                    sharedContentState = rememberSharedContentState(
                                        playlistSharedKey(playlist.id),
                                    ),
                                    animatedVisibilityScope = visibility,
                                    resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                                ),
                        )
                    }
                },
                onEdit = onEdit,
                onPickQuality = onPickQuality,
                onCandidates = onCandidates,
                onPreview = onPreview,
            )
        }
    }
}

@Composable
private fun PlaylistDetailHeader(
    playlist: OpenedPlaylist,
    songCount: Int,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    CardSlice(
        position = SlicePosition.Single,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = playlist.title,
                style = ZeroTheme.typography.title,
                color = colors.content,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.playlist_detail_count, songCount),
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TrackList(
    state: RecognizeUiState,
    listState: LazyListState,
    bottomPadding: Dp,
    topPadding: Dp,
    countTemplate: String?,
    countValue: Int,
    controller: RecognizeController,
    preview: ChorusPreviewController,
    leading: (@Composable () -> Unit)? = null,
    onEdit: (TrackEntity) -> Unit,
    onPickQuality: (TrackEntity) -> Unit,
    onCandidates: (TrackEntity) -> Unit,
    onPreview: (TrackEntity) -> Unit,
) {
    val tracks = state.tracks
    val selectedCount = state.selectedIds.size
    val reducedMotion = LocalReducedMotion.current
    val ready = state.tracks.any {
        it.id in state.selectedIds && it.source != null && !it.rid.isNullOrBlank()
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = dockPadding(top = topPadding + 4.dp, bottom = bottomPadding + 56.dp),
    ) {
        if (leading != null) {
            item(key = "leading") { leading() }
        }
        item(key = "preview_bar_${state.previewPaths.joinToString("|")}") {
            BatchPreviewCard(
                paths = state.previewPaths,
                selectedCount = selectedCount,
                totalCount = tracks.size,
                batchLevel = state.batchLevel,
                ready = ready,
                onDeleteSelected = controller::askDeleteSelected,
                onPickLevel = controller::openBatchQualityDialog,
                onDownload = controller::openPrecheck,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (state.lowConfidence) {
            item(key = "low_confidence") {
                Text(
                    text = stringResource(R.string.recognize_low_confidence),
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        item(key = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (countTemplate != null) {
                    val countText = String.format(java.util.Locale.getDefault(), countTemplate, countValue)
                    AnimatedContent(
                        targetState = countText,
                        transitionSpec = {
                            if (reducedMotion) ZeroMotion.crossFade() else ZeroMotion.textTicker()
                        },
                        modifier = Modifier.weight(1f),
                        label = "trackCount",
                    ) { text ->
                        Text(
                            text = text,
                            style = ZeroTheme.typography.title,
                            color = ZeroTheme.colors.content,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeaderAction(
                        text = stringResource(
                            if (state.allSelected) R.string.recognize_deselect_all else R.string.recognize_select_all,
                        ),
                        onClick = controller::toggleSelectAll,
                    )
                    HeaderAction(
                        text = stringResource(R.string.recognize_invert),
                        onClick = controller::invertSelection,
                    )
                    HeaderAction(
                        text = stringResource(R.string.recognize_only_undownloaded),
                        onClick = controller::selectOnlyUndownloaded,
                    )
                }
            }
        }
        itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
            val currentTrack by rememberUpdatedState(track)
            val currentOnEdit by rememberUpdatedState(onEdit)
            val currentOnQuality by rememberUpdatedState(onPickQuality)
            val currentOnCandidates by rememberUpdatedState(onCandidates)
            val currentOnPreview by rememberUpdatedState(onPreview)
            val toggle = remember(track.id) { { controller.toggle(track.id) } }
            val delete = remember(track.id) { { controller.deleteTrack(track.id) } }
            val edit = remember(track.id) { { currentOnEdit(currentTrack) } }
            val quality = remember(track.id) { { currentOnQuality(currentTrack) } }
            val candidates = remember(track.id) { { currentOnCandidates(currentTrack) } }
            val startPreview = remember(track.id) { { currentOnPreview(currentTrack) } }
            TrackRow(
                track = track,
                selected = track.id in state.selectedIds,
                matching = track.id in state.matchingIds || track.status == TRACK_STATUS_PENDING,
                preview = preview,
                onToggle = toggle,
                onEdit = edit,
                onDelete = delete,
                onPickQuality = quality,
                onCandidates = candidates,
                onPreview = startPreview,
                modifier = Modifier
                    .animateItem(
                fadeInSpec = tween(200, easing = FastOutSlowInEasing),
                fadeOutSpec = tween(150, easing = FastOutSlowInEasing),
            ),
            )
        }
    }
}

@Composable
private fun HeaderAction(text: String, onClick: () -> Unit) {
    TextButton(
        text = text,
        onClick = onClick,
        minWidth = 72.dp,
        minHeight = 34.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        textStyle = ZeroTheme.typography.label.copy(
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

@Composable
private fun TrackRow(
    track: TrackEntity,
    selected: Boolean,
    matching: Boolean,
    preview: ChorusPreviewController,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPickQuality: () -> Unit,
    onCandidates: () -> Unit,
    onPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ZeroTheme.colors
    val count = remember(track.candidatesJson) { candidateCount(track.candidatesJson) }
    val unsupported = track.source != null && track.level != null &&
        !LevelPolicy.supports(track.source, track.level)
    val previewActive = preview.activeTrackId == track.id
    val previewStatus = if (previewActive) preview.status else PreviewStatus.Idle
    val canPreview = track.source != null && !track.rid.isNullOrBlank()
    CardSlice(
        position = SlicePosition.Single,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(
                state = if (selected) ToggleableState.On else ToggleableState.Off,
                onClick = onToggle,
                modifier = Modifier.padding(10.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.title,
                        style = ZeroTheme.typography.title,
                        color = colors.content,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onEdit)
                            .padding(vertical = 2.dp),
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Delete.vector(),
                            contentDescription = stringResource(R.string.recognize_delete),
                            modifier = Modifier.size(18.dp),
                            tint = colors.contentMuted,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 1.dp),
                ) {
                    Text(
                        text = track.artist.ifBlank { stringResource(R.string.recognize_unknown_artist) },
                        style = ZeroTheme.typography.body,
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TrackStatusBadge(track = track, matching = matching)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (track.source != null && track.level != null) {
                            InfoChip(
                                text = "${platformName(track.source)} · ${levelName(track.level)}",
                                onClick = onPickQuality,
                            )
                            if (unsupported) {
                                Text(
                                    text = stringResource(R.string.recognize_level_unsupported),
                                    style = ZeroTheme.typography.caption,
                                    color = colors.danger,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                            val label = if (matching || track.status == TRACK_STATUS_UNMATCHED) {
                                stringResource(R.string.recognize_manual_search)
                            } else {
                                stringResource(R.string.recognize_candidates, count.coerceAtLeast(1))
                            }
                            InfoChip(
                                text = label,
                                accent = true,
                                onClick = onCandidates,
                            )
                        } else if (!matching) {
                            InfoChip(
                                text = stringResource(R.string.recognize_manual_search),
                                accent = true,
                                onClick = onCandidates,
                            )
                        }
                    }
                    if (canPreview) {
                        Spacer(Modifier.width(6.dp))
                        PreviewButton(
                            active = previewActive,
                            status = previewStatus,
                            onClick = onPreview,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = previewActive && previewStatus != PreviewStatus.Error &&
                        previewStatus != PreviewStatus.Idle,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(160)),
                ) {
                    PreviewProgress(preview)
                }
            }
        }
    }
}

@Composable
private fun PreviewButton(
    active: Boolean,
    status: PreviewStatus,
    onClick: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val busy = active && (status is PreviewStatus.Preparing || status is PreviewStatus.Buffering)
    val playing = active && status is PreviewStatus.Playing
    val background by animateColorAsState(
        targetValue = if (active) colors.accent else colors.accent.copy(alpha = 0.12f),
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "previewButtonBackground",
    )
    val tint by animateColorAsState(
        targetValue = if (active) colors.onAccent else colors.accent,
        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
        label = "previewButtonTint",
    )
    // 0 = loading, 1 = playing, 2 = idle: only the glyph cross-fades, the circle stays put.
    val glyph = when {
        busy -> 0
        playing -> 1
        else -> 2
    }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = glyph,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                        scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.7f))
                        .togetherWith(fadeOut(tween(120)))
                }
            },
            label = "previewButtonGlyph",
        ) { mode ->
            when (mode) {
                0 -> LoadingIndicator(
                    size = 16.dp,
                    strokeWidth = 2.dp,
                    color = tint,
                )
                else -> Icon(
                    imageVector = if (mode == 1) {
                        MiuixIcons.Symbol.Pause.vector()
                    } else {
                        MiuixIcons.Symbol.Play.vector()
                    },
                    contentDescription = stringResource(
                        if (mode == 1) R.string.recognize_stop_preview else R.string.recognize_play_preview,
                    ),
                    modifier = Modifier.size(17.dp),
                    tint = tint,
                )
            }
        }
    }
}

@Composable
private fun PreviewProgress(preview: ChorusPreviewController) {
    val colors = ZeroTheme.colors
    val status = preview.status
    val position = preview.positionMs
    val duration = preview.durationMs.coerceAtLeast(1L)
    val preparing = status is PreviewStatus.Preparing || status is PreviewStatus.Buffering
    val progress = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    if (preparing) R.string.recognize_preview_preparing else R.string.recognize_preview_playing,
                ),
                style = ZeroTheme.typography.caption,
                fontSize = 11.sp,
                color = colors.accent,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (preparing) "" else "${formatTime(position)} / ${formatTime(duration)}",
                style = ZeroTheme.typography.caption,
                fontSize = 11.sp,
                color = colors.contentMuted,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = if (preparing) null else progress,
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        )
    }
}

private enum class TrackBadgeKind { Matching, Matched, NeedsConfirm, Unmatched }

@Composable
private fun TrackStatusBadge(track: TrackEntity, matching: Boolean) {
    val colors = ZeroTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val kind = when {
        matching -> TrackBadgeKind.Matching
        track.status == TRACK_STATUS_MATCHED -> TrackBadgeKind.Matched
        track.status == TRACK_STATUS_NEEDS_CONFIRM -> TrackBadgeKind.NeedsConfirm
        else -> TrackBadgeKind.Unmatched
    }
    fun tintOf(badge: TrackBadgeKind) = when (badge) {
        TrackBadgeKind.Matching, TrackBadgeKind.NeedsConfirm -> colors.accent
        TrackBadgeKind.Matched -> colors.success
        TrackBadgeKind.Unmatched -> colors.danger
    }
    // The capsule tint eases between states while the label cross-fades and settles with a
    // light spring, so a row resolving from "matching" to "matched" reads as one event
    // instead of a hard text swap.
    val tint by animateColorAsState(
        targetValue = tintOf(kind),
        animationSpec = tween(if (reducedMotion) 0 else 260, easing = FastOutSlowInEasing),
        label = "trackBadgeTint",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = kind,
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
            label = "trackBadge",
        ) { badge ->
            val badgeTint = tintOf(badge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (badge == TrackBadgeKind.Matching) {
                    LoadingIndicator(size = 10.dp, strokeWidth = 1.5.dp, color = badgeTint)
                }
                Text(
                    text = stringResource(
                        when (badge) {
                            TrackBadgeKind.Matching -> R.string.recognize_status_matching
                            TrackBadgeKind.Matched -> R.string.recognize_status_matched
                            TrackBadgeKind.NeedsConfirm -> R.string.recognize_status_needs_confirm
                            TrackBadgeKind.Unmatched -> R.string.recognize_status_unmatched
                        },
                    ),
                    style = ZeroTheme.typography.caption,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeTint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun InfoChip(
    text: String,
    onClick: () -> Unit,
    accent: Boolean = false,
) {
    val colors = ZeroTheme.colors
    val container = if (accent) colors.accent.copy(alpha = 0.12f) else colors.page
    val foreground = if (accent) colors.accent else colors.content
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = ZeroTheme.typography.caption,
            color = foreground,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun QualityPickerDialog(
    options: List<String>,
    selected: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ZeroTheme.colors
    ManagedDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.player_quality_title),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            options.forEach { level ->
                val isSelected = level == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPick(level) }
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = levelName(level),
                        modifier = Modifier.weight(1f),
                        style = ZeroTheme.typography.body,
                        color = if (isSelected) colors.accent else colors.content,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Ok.vector(),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = colors.accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                text = stringResource(R.string.cancel),
                onClick = { close() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CandidateSheet(
    track: TrackEntity,
    controller: RecognizeController,
    onDismiss: () -> Unit,
) {
    val candidates = remember(track.candidatesJson) { CandidateCodec.decode(track.candidatesJson) }
    val hasCandidates = candidates.isNotEmpty()
    var manual by remember(track.id) { mutableStateOf(!hasCandidates) }
    ManagedBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(
            if (manual) R.string.recognize_manual_search else R.string.recognize_candidate_title,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 4.dp),
        ) {
            AnimatedContent(
                targetState = manual,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                },
                label = "candidateMode",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(392.dp),
            ) { isManual ->
                if (!isManual) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            items(candidates, key = { "${it.song.source}:${it.song.rid}" }) { candidate ->
                                val song = candidate.song
                                val current = song.source == track.source && song.rid == track.rid
                                CandidateRow(
                                    song = song,
                                    selected = current,
                                    onClick = {
                                        controller.selectCandidate(track.id, candidate)
                                        close { onDismiss() }
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            text = stringResource(R.string.recognize_manual_search),
                            onClick = { manual = true },
                            modifier = Modifier.fillMaxWidth(),
                            minHeight = 46.dp,
                        )
                    }
                } else {
                    ManualSearchPanel(
                        track = track,
                        hasCandidates = hasCandidates,
                        controller = controller,
                        onPick = { song ->
                            controller.selectCandidate(track.id, MatchCandidate(song, 1.0))
                            close { onDismiss() }
                        },
                        onBack = { manual = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(
    song: SongItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = ZeroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongCover(song = song, size = 48.dp, corner = 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.name,
                style = ZeroTheme.typography.body,
                color = if (selected) colors.accent else colors.content,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            val subtitle = listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = subtitle.ifEmpty { stringResource(R.string.recognize_unknown_artist) },
                style = ZeroTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Badge(text = platformName(song.source), accent = false)
                val topLevel = song.quality.lastOrNull()?.level?.takeIf { it.isNotBlank() }
                    ?: LevelPolicy.levelsHighToLow(song.source).firstOrNull()
                if (topLevel != null) {
                    Badge(text = levelName(topLevel), accent = true)
                }
                if (song.duration.isNotBlank()) {
                    Text(
                        text = song.duration,
                        style = ZeroTheme.typography.caption,
                        color = colors.contentMuted,
                        maxLines = 1,
                    )
                }
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = MiuixIcons.Symbol.Ok.vector(),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colors.accent,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualSearchPanel(
    track: TrackEntity,
    hasCandidates: Boolean,
    controller: RecognizeController,
    onPick: (SongItem) -> Unit,
    onBack: () -> Unit,
) {
    val colors = ZeroTheme.colors
    val scope = rememberCoroutineScope()
    var source by rememberSaveable(track.id) { mutableStateOf(track.source ?: "kw") }
    val keywordState = remember(track.id) {
        TextFieldState(listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" "))
    }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var job by remember { mutableStateOf<Job?>(null) }

    val startSearch = {
        val keyword = keywordState.text.toString().trim()
        if (keyword.isNotEmpty()) {
            job?.cancel()
            searching = true
            failed = false
            searched = false
            results = emptyList()
            job = scope.launch {
                val outcome = controller.manualSearch(source, keyword)
                searching = false
                searched = true
                outcome.onSuccess { results = it }.onFailure { failed = true }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SourceConfig.allSourceIds().forEach { id ->
                val active = id == source
                Row(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(if (active) colors.accent else colors.page)
                        .clickable {
                            source = id
                            results = emptyList()
                            searched = false
                            failed = false
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = platformName(id),
                        style = ZeroTheme.typography.label,
                        color = if (active) colors.onAccent else colors.content,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                state = keywordState,
                label = stringResource(R.string.recognize_manual_hint),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                text = stringResource(R.string.search_action),
                onClick = startSearch,
                enabled = !searching && keywordState.text.isNotBlank(),
                variant = ButtonVariant.Primary,
                minWidth = 72.dp,
                minHeight = 48.dp,
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            when {
                searching -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LoadingIndicator(size = 18.dp, strokeWidth = 2.dp, color = colors.accent)
                    Text(
                        text = stringResource(R.string.recognize_manual_searching),
                        style = ZeroTheme.typography.body,
                        color = colors.contentMuted,
                    )
                }
                failed -> Text(
                    text = stringResource(R.string.recognize_manual_failed),
                    style = ZeroTheme.typography.body,
                    color = colors.contentMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                searched && results.isEmpty() -> Text(
                    text = stringResource(R.string.recognize_manual_empty),
                    style = ZeroTheme.typography.body,
                    color = colors.contentMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                results.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results, key = { "${it.source}:${it.rid}" }) { song ->
                        CandidateRow(
                            song = song,
                            selected = song.source == track.source && song.rid == track.rid,
                            onClick = { onPick(song) },
                        )
                    }
                }
            }
        }
        if (hasCandidates) {
            Spacer(Modifier.height(6.dp))
            TextButton(
                text = stringResource(R.string.recognize_manual_back),
                onClick = {
                    job?.cancel()
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
                minHeight = 44.dp,
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun EditTrackDialog(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    val titleState = remember(track.id) { TextFieldState(track.title) }
    val artistState = remember(track.id) { TextFieldState(track.artist) }
    val title = titleState.text.toString()
    WindowDialog(
        show = true,
        title = stringResource(R.string.recognize_edit_title),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                state = titleState,
                label = stringResource(R.string.recognize_edit_name),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                state = artistState,
                label = stringResource(R.string.recognize_edit_artist),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.recognize_edit_save),
                    onClick = { onSave(title, artistState.text.toString()) },
                    enabled = title.isNotBlank(),
                    variant = ButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@StringRes
private fun importKindRes(kind: ImportKind): Int = when (kind) {
    ImportKind.PLAYLIST -> R.string.import_kind_playlist
    ImportKind.TRACK -> R.string.import_kind_track
}

/** File picked through SAF: its display name and UTF-8 text. */
private sealed interface PickedPlaylistFile {
    data class Ok(val name: String, val text: String) : PickedPlaylistFile
    data object TooLarge : PickedPlaylistFile
    data object Failed : PickedPlaylistFile
}

private const val MAX_PLAYLIST_FILE_BYTES = 1_000_000

/** Reads a `.txt` / `.m3u` playlist chosen by the user, refusing files above 1 MB. */
private suspend fun readPlaylistFile(context: Context, uri: Uri): PickedPlaylistFile =
    withContext(Dispatchers.IO) {
        try {
            val name = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "playlist.txt"
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext PickedPlaylistFile.Failed
            val bytes = stream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PLAYLIST_FILE_BYTES) return@withContext PickedPlaylistFile.TooLarge
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            PickedPlaylistFile.Ok(name, String(bytes, Charsets.UTF_8))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            PickedPlaylistFile.Failed
        }
    }

/** Parses a pasted link or playlist text, previews the songs, then replaces or appends them. */
@Composable
private fun ImportLinkDialog(
    dialog: ImportDialogState,
    hasTracks: Boolean,
    onDismiss: () -> Unit,
    onParse: (String) -> Unit,
    onPickFile: () -> Unit,
    onApply: (ImportApplyMode) -> Unit,
    onSavePlaylist: (String) -> Unit,
) {
    val input = remember { TextFieldState(dialog.text) }
    var naming by remember { mutableStateOf<TextFieldState?>(null) }
    val defaultPlaylistName = stringResource(R.string.playlist_default_name)
    val result = dialog.result
    WindowDialog(
        show = true,
        title = stringResource(R.string.import_dialog_title),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (result == null) {
                Text(
                    text = stringResource(R.string.import_dialog_hint),
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                )
                Spacer(Modifier.height(10.dp))
                TextField(
                    state = input,
                    label = stringResource(R.string.import_link_label),
                    useLabelAsPlaceholder = true,
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                    enabled = !dialog.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                dialog.failure?.let { failure ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(importFailureRes(failure)),
                        style = ZeroTheme.typography.body,
                        color = ZeroTheme.colors.danger,
                    )
                }
                if (dialog.busy) {
                    Spacer(Modifier.height(12.dp))
                    if (dialog.progressTotal > 0) {
                        Text(
                            text = stringResource(
                                R.string.import_matching,
                                dialog.progressDone,
                                dialog.progressTotal,
                            ),
                            style = ZeroTheme.typography.caption,
                            color = ZeroTheme.colors.contentMuted,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = dialog.progressDone.toFloat() / dialog.progressTotal,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(if (dialog.busy) R.string.import_parsing else R.string.import_parse),
                        onClick = { onParse(input.text.toString()) },
                        enabled = !dialog.busy && input.text.isNotBlank(),
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    text = stringResource(R.string.import_pick_file),
                    onClick = onPickFile,
                    enabled = !dialog.busy,
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    text = result.title.ifBlank { stringResource(importKindRes(result.kind)) },
                    style = ZeroTheme.typography.title,
                    color = ZeroTheme.colors.content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Badge(
                        text = if (result.platformId == PLAYLIST_PLATFORM_TEXT) {
                            stringResource(R.string.import_tag_text)
                        } else {
                            platformName(result.platformId)
                        },
                        accent = true,
                    )
                    Badge(text = stringResource(importKindRes(result.kind)), accent = false)
                    Text(
                        text = stringResource(R.string.import_song_count, result.songs.size),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                    )
                }
                if (result.skippedCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.import_skipped, result.skippedCount),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                    )
                }
                if (result.truncated) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.import_truncated, result.songs.size),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.contentMuted,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = result.songs.take(5).joinToString("\n") { song ->
                        "· ${song.name}${if (song.artist.isNotBlank()) " - ${song.artist}" else ""}"
                    },
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.saved) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.import_saved_playlist),
                        style = ZeroTheme.typography.caption,
                        color = ZeroTheme.colors.accent,
                    )
                }
                Spacer(Modifier.height(16.dp))
                val nameState = naming
                if (nameState != null) {
                    TextField(
                        state = nameState,
                        label = stringResource(R.string.playlist_name_label),
                        useLabelAsPlaceholder = true,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(
                            text = stringResource(R.string.cancel),
                            onClick = { naming = null },
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.ok),
                            onClick = {
                                onSavePlaylist(nameState.text.toString())
                                naming = null
                            },
                            enabled = nameState.text.isNotBlank(),
                            variant = ButtonVariant.Primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    TextButton(
                        text = stringResource(
                            if (hasTracks) R.string.import_action_replace else R.string.import_action_use,
                        ),
                        onClick = { onApply(ImportApplyMode.REPLACE) },
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (hasTracks) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            text = stringResource(R.string.import_action_append),
                            onClick = { onApply(ImportApplyMode.APPEND) },
                            variant = ButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (!result.saved) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            text = stringResource(R.string.import_save_playlist),
                            onClick = {
                                naming = TextFieldState(result.title.ifBlank { defaultPlaylistName })
                            },
                            variant = ButtonVariant.Secondary,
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

/** Lists "我的歌单" with open / refresh / rename / delete actions; rename and delete are inline. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PlaylistsContent(
    playlists: List<SavedPlaylistEntity>,
    refreshingIds: Set<String>,
    padding: PaddingValues,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onOpen: (String) -> Unit,
    onRefresh: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var renameTarget by remember { mutableStateOf<SavedPlaylistEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<SavedPlaylistEntity?>(null) }
    val rename = renameTarget
    val delete = deleteTarget

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (playlists.isEmpty()) {
            Text(
                text = stringResource(R.string.playlist_dialog_empty),
                style = ZeroTheme.typography.body,
                color = ZeroTheme.colors.contentMuted,
                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            )
        } else {
            playlists.forEachIndexed { index, item ->
                key(item.id) {
                    val sharedModifier = with(shared) {
                        Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(
                                playlistSharedKey(item.id),
                            ),
                            animatedVisibilityScope = visibility,
                            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                        )
                    }
                    SavedPlaylistRow(
                        item = item,
                        refreshing = item.id in refreshingIds,
                        modifier = Modifier
                                                        .then(sharedModifier),
                        onOpen = { onOpen(item.id) },
                        onRefresh = { onRefresh(item.id) },
                        onRename = { renameTarget = item },
                        onDelete = { deleteTarget = item },
                    )
                }
            }
        }
    }

    if (rename != null) {
        val nameState = remember(rename.id) { TextFieldState(rename.title) }
        WindowDialog(
            show = true,
            title = stringResource(R.string.playlist_rename_title),
            onDismissRequest = { renameTarget = null },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TextField(
                    state = nameState,
                    label = stringResource(R.string.playlist_name_label),
                    useLabelAsPlaceholder = true,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = { renameTarget = null },
                        variant = ButtonVariant.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(R.string.ok),
                        onClick = {
                            onRename(rename.id, nameState.text.toString())
                            renameTarget = null
                        },
                        enabled = nameState.text.isNotBlank(),
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (delete != null) {
        WindowDialog(
            show = true,
            title = stringResource(R.string.playlist_delete_title),
            onDismissRequest = { deleteTarget = null },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(
                        R.string.playlist_delete_message,
                        delete.title,
                        delete.songCount,
                    ),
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
                            onDelete(delete.id)
                            deleteTarget = null
                        },
                        variant = ButtonVariant.Primary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedPlaylistRow(
    item: SavedPlaylistEntity,
    refreshing: Boolean,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    CardSlice(
        position = SlicePosition.Single,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        onClick = onOpen,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = item.title,
                style = ZeroTheme.typography.title,
                color = ZeroTheme.colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            val platformLabel = if (item.platform == PLAYLIST_PLATFORM_TEXT) {
                stringResource(R.string.import_tag_text)
            } else {
                platformName(item.platform)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.playlist_song_count, item.songCount),
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                )
                Text(
                    text = " · $platformLabel",
                    style = ZeroTheme.typography.caption,
                    color = ZeroTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                HeaderAction(text = stringResource(R.string.playlist_open), onClick = onOpen)
                if (item.sourceUrl.isNotBlank()) {
                    HeaderAction(
                        text = stringResource(if (refreshing) R.string.import_parsing else R.string.playlist_refresh),
                        onClick = { if (!refreshing) onRefresh() },
                    )
                }
                HeaderAction(text = stringResource(R.string.playlist_rename), onClick = onRename)
                HeaderAction(text = stringResource(R.string.playlist_delete), onClick = onDelete)
            }
        }
    }
}
