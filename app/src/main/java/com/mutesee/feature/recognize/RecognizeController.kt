package com.mutesee.feature.recognize

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.mutesee.ZeroApp
import com.mutesee.R
import com.mutesee.data.AppLogger
import com.mutesee.data.download.DownloadEngine
import com.mutesee.data.download.DownloadRequest
import com.mutesee.data.download.DownloadedIndex
import com.mutesee.data.playlist.SavedPlaylistEntity
import com.mutesee.data.playlist.SavedPlaylistRepository
import com.mutesee.data.recognize.BatchEntity
import com.mutesee.data.recognize.RecognizeDatabase
import com.mutesee.data.recognize.TrackEntity
import com.mutesee.core.ocr.ImagePrep
import com.mutesee.core.ocr.OcrEngine
import com.mutesee.core.ocr.TrackParser
import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.MatchOutcome
import com.mutesee.core.source.MatchResult
import com.mutesee.core.source.MatchService
import com.mutesee.core.source.PrecheckManager
import com.mutesee.core.source.PrecheckOutcome
import com.mutesee.core.source.PrecheckRequest
import com.mutesee.core.source.PrecheckState
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.imports.ImportException
import com.mutesee.core.source.imports.ImportFailure
import com.mutesee.core.source.imports.ImportKind
import com.mutesee.core.source.imports.ImportPlatform
import com.mutesee.core.source.imports.ImportedPlaylist
import com.mutesee.core.source.imports.LinkImporter
import com.mutesee.core.source.imports.TextPlaylistParser
import com.mutesee.core.source.util.ChineseText
import androidx.room.withTransaction
import com.mutesee.core.ocr.ParseResult
import com.mutesee.core.ocr.ParsedTrack
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class RecognizeFailure { LoadFailed, OcrFailed }

enum class RecognizeNotice {
    NoImageInClipboard,
    CaptureDenied,
    CaptureFailed,
    OverlayDenied,
}

/** Frozen snapshot of one selected song while the download check sheet is open. */
data class PrecheckTrack(
    val id: String,
    val title: String,
    val artist: String,
    val source: String,
    val rid: String,
    val level: String,
    val album: String = "",
    val coverUrl: String = "",
)

data class PrecheckUiState(
    val tracks: List<PrecheckTrack> = emptyList(),
    val level: String = LevelPolicy.DEFAULT_LEVEL,
    val running: Boolean = true,
    val done: Int = 0,
    val outcomes: Map<String, PrecheckOutcome> = emptyMap(),
) {
    val total: Int get() = tracks.size
    val availableCount: Int
        get() = tracks.count { outcomes[it.id]?.state == com.mutesee.core.source.PrecheckState.Available }
    val failedCount: Int get() = tracks.count { outcomes.containsKey(it.id) } - availableCount
}

data class RecognizeUiState(
    val busy: Boolean = false,
    val previewPaths: List<String> = emptyList(),
    val batchId: String? = null,
    val tracks: List<TrackEntity> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val matchingIds: Set<String> = emptySet(),
    val batchLevel: String = LevelPolicy.DEFAULT_LEVEL,
    val failure: RecognizeFailure? = null,
    val emptyResult: Boolean = false,
    val lowConfidence: Boolean = false,
    val notice: RecognizeNotice? = null,
    val precheck: PrecheckUiState? = null,
    /** Batch quality picker opened from the dock capsule; rendered by the recognise page. */
    val batchQualityDialog: Boolean = false,
    /** Confirmation for removing every selected track at once. */
    val confirmDeleteSelected: Boolean = false,
    /** Playlist / song link / text import dialog; null when closed. */
    val importDialog: ImportDialogState? = null,
    /** "我的歌单" (saved playlists) list page; true while open. */
    val savedPlaylistsOpen: Boolean = false,
    /** A saved playlist opened as a detail page in the recognise tab; null when closed. */
    val openedPlaylist: OpenedPlaylist? = null,
    /** Saved playlists whose share link is being re-fetched right now. */
    val refreshingPlaylistIds: Set<String> = emptySet(),
    /** Number of already-downloaded songs in the pending batch; drives the dedup confirm dialog. */
    val confirmDownloadDuplicates: Int? = null,
) {
    val previewPath: String? get() = previewPaths.firstOrNull()
    val allSelected: Boolean get() = tracks.isNotEmpty() && selectedIds.size == tracks.size
}

/** Saved playlist shown as a recognise-style detail page. */
data class OpenedPlaylist(
    val id: String,
    val title: String,
    val songCount: Int,
)

/** State of the import dialog: input text, parse/match progress, preview or failure. */
data class ImportDialogState(
    val text: String = "",
    /** Display name of the picked file, used as the playlist title fallback for text files. */
    val fileName: String = "",
    val busy: Boolean = false,
    /** 0..progressTotal while matching text playlist songs. */
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val result: ImportPreview? = null,
    val failure: ImportFailure? = null,
)

enum class ImportApplyMode { REPLACE, APPEND }

/** Runs OCR, parses songs, matches them and keeps the current batch in Room. */
class RecognizeController(
    private val scope: CoroutineScope,
    private val appContext: Context,
    private val ocr: OcrEngine,
    database: RecognizeDatabase,
    private val matchService: MatchService,
    private val precheckManager: PrecheckManager,
    private val downloadEngine: DownloadEngine,
    private val linkImporter: LinkImporter,
    private val savedPlaylists: SavedPlaylistRepository,
) {
    private val database = database
    private val dao = database.recognizeDao()
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = mutableStateOf(RecognizeUiState())
    val state: State<RecognizeUiState> get() = _state
    private val _savedPlaylists = mutableStateOf<List<SavedPlaylistEntity>>(emptyList())
    /** "我的歌单" rows, newest first. */
    val savedPlaylistList: State<List<SavedPlaylistEntity>> get() = _savedPlaylists
    private var job: Job? = null
    private val matchJobs = HashMap<String, Job>()
    private val matchPermits = Semaphore(MATCH_CONCURRENCY)
    private var precheckJob: Job? = null
    private var precheckToken = 0
    private var lastDownloadDispatchAt = 0L
    private var importJob: Job? = null
    private var autoRefreshed = false

    /** Recognise session saved while a saved-playlist detail page is open. */
    private data class PlaylistReturnState(
        val tracks: List<TrackEntity>,
        val selectedIds: Set<String>,
        val matchingIds: Set<String>,
        val batchId: String?,
        val batchLevel: String,
        val previewPaths: List<String>,
        val lowConfidence: Boolean,
        val emptyResult: Boolean,
        val failure: RecognizeFailure?,
    )

    private var playlistReturn: PlaylistReturnState? = null

    init {
        scope.launch {
            savedPlaylists.observe().collect { list ->
                _savedPlaylists.value = list
                if (!autoRefreshed && list.isNotEmpty()) {
                    autoRefreshed = true
                    autoRefreshSavedPlaylists(list)
                }
            }
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val batch = dao.latestBatch() ?: return@withContext null
                val tracks = dao.tracksForBatch(batch.id)
                batch to tracks
            } ?: return@launch
            if (_state.value.batchId == null && !_state.value.busy && _state.value.tracks.isEmpty()) {
                val (batch, tracks) = loaded
                _state.value = RecognizeUiState(
                    previewPaths = batchPaths(batch),
                    batchId = batch.id,
                    tracks = tracks,
                    selectedIds = tracks.filter { it.status == TRACK_STATUS_MATCHED }.map { it.id }.toSet(),
                    batchLevel = restoredBatchLevel(tracks),
                )
                tracks.filter { it.rid.isNullOrBlank() || it.status == TRACK_STATUS_PENDING }
                    .forEach { startMatch(it.id) }
            }
        }
    }

    private fun restoredBatchLevel(tracks: List<TrackEntity>): String =
        restoredBatchLevel(
            saved = prefs.getString(KEY_BATCH_LEVEL, null),
            validLevels = LevelPolicy.BATCH_LEVELS,
            defaultLevel = LevelPolicy.DEFAULT_LEVEL,
            trackLevels = tracks.map { it.level },
        )

    private fun savedBatchLevel(): String =
        prefs.getString(KEY_BATCH_LEVEL, null)
            ?.takeIf { it in LevelPolicy.BATCH_LEVELS }
            ?: LevelPolicy.DEFAULT_LEVEL

    fun recognizeUri(uri: Uri) {
        startPipeline {
            val dir = File(appContext.filesDir, "recognize").apply { mkdirs() }
            val file = File(dir, "image_${UUID.randomUUID()}.jpg")
            val bitmap = ImagePrep.decode(appContext, uri) ?: error("Image could not be decoded")
            val saved = try {
                ImagePrep.saveJpeg(bitmap, file)
            } catch (e: Throwable) {
                bitmap.recycle()
                throw e
            }
            if (saved == null) {
                bitmap.recycle()
                error("Image could not be saved")
            }
            listOf(LoadedImage(saved.absolutePath, bitmap))
        }
    }

    fun recognizeFile(path: String) = recognizeFiles(listOf(path))

    fun recognizeFiles(paths: List<String>) {
        if (paths.isEmpty()) return
        startPipeline { paths.filter { File(it).exists() }.map { LoadedImage(it) } }
    }

    fun recognizeText(text: String) {
        if (text.isBlank()) return
        job?.cancel()
        cancelMatches()
        job = scope.launch {
            _state.value = RecognizeUiState(busy = true)
            try {
                val started = SystemClock.elapsedRealtime()
                val parsed = withContext(Dispatchers.Default) { TrackParser.parseText(text) }
                AppLogger.i(
                    "Recognize",
                    "text input ${text.length} chars -> ${parsed.tracks.size} tracks in ${SystemClock.elapsedRealtime() - started}ms",
                )
                if (parsed.tracks.isEmpty()) {
                    _state.value = RecognizeUiState(busy = false, emptyResult = true, lowConfidence = true)
                    return@launch
                }
                val tracks = persist(parsed, source = "text", imagePaths = emptyList())
                _state.value = RecognizeUiState(
                    busy = false,
                    batchId = tracks.firstOrNull()?.batchId,
                    tracks = tracks,
                    lowConfidence = parsed.lowConfidence,
                    batchLevel = savedBatchLevel(),
                )
                startInsertedMatches(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Recognize", "text parse failed: ${e.message ?: e.javaClass.simpleName}")
                _state.value = RecognizeUiState(busy = false, failure = RecognizeFailure.LoadFailed)
            }
        }
    }

    private data class LoadedImage(val path: String, val bitmap: Bitmap? = null)

    private suspend fun persist(
        parsed: ParseResult,
        source: String,
        imagePaths: List<String>,
    ): List<TrackEntity> {
        val now = System.currentTimeMillis()
        val batchId = UUID.randomUUID().toString()
        val tracks = parsed.tracks.mapIndexed { index, track ->
            TrackEntity(
                id = UUID.randomUUID().toString(),
                batchId = batchId,
                rawText = track.rawText,
                title = track.title,
                artist = track.artist,
                album = track.album,
                confidence = track.confidence,
                status = TRACK_STATUS_PENDING,
                createdAt = now + index,
            )
        }
        val batch = BatchEntity(
            id = batchId,
            source = source,
            imagePath = imagePaths.firstOrNull(),
            imagePaths = imagePaths.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            createdAt = now,
        )
        withContext(Dispatchers.IO) {
            database.withTransaction {
                dao.insertBatch(batch)
                dao.insertTracks(tracks)
            }
        }
        return tracks
    }

    private fun startPipeline(load: suspend () -> List<LoadedImage>) {
        job?.cancel()
        cancelMatches()
        job = scope.launch {
            _state.value = RecognizeUiState(busy = true)
            var phase = RecognizeFailure.LoadFailed
            val loaded = ArrayList<LoadedImage>()
            try {
                val items = withContext(Dispatchers.IO) { load() }
                loaded.addAll(items)
                if (items.isEmpty()) {
                    _state.value = RecognizeUiState(busy = false, failure = RecognizeFailure.LoadFailed)
                    return@launch
                }
                val paths = items.map { it.path }
                _state.value = RecognizeUiState(busy = true, previewPaths = paths)
                phase = RecognizeFailure.OcrFailed
                val merged = LinkedHashMap<String, ParsedTrack>()
                var lowConfidence = false
                for ((index, item) in items.withIndex()) {
                    val bitmap = item.bitmap
                        ?: withContext(Dispatchers.IO) { ImagePrep.decodeFile(File(item.path), ImagePrep.MaxEdge) }
                        ?: error("Image could not be decoded")
                    val started = SystemClock.elapsedRealtime()
                    val parsed = try {
                        withContext(Dispatchers.Default) {
                            parseScreenshot(ocr.recognize(bitmap))
                        }
                    } finally {
                        runCatching { if (!bitmap.isRecycled) bitmap.recycle() }
                    }
                    AppLogger.i(
                        "OCR",
                        "image ${index + 1}/${items.size}: ${SystemClock.elapsedRealtime() - started}ms, " +
                            "tracks=${parsed.tracks.size}, lowConfidence=${parsed.lowConfidence}",
                    )
                    lowConfidence = lowConfidence || parsed.lowConfidence
                    for (track in parsed.tracks) {
                        val key = trackKey(track)
                        val existing = merged[key]
                        if (existing == null || track.confidence > existing.confidence) {
                            merged[key] = if (existing == null) track else track.copy(rawText = existing.rawText)
                        }
                    }
                }
                val tracksParsed = merged.values.toList()
                if (tracksParsed.isEmpty()) {
                    _state.value = RecognizeUiState(
                        busy = false,
                        previewPaths = paths,
                        emptyResult = true,
                        lowConfidence = true,
                    )
                    return@launch
                }
                val combined = ParseResult(
                    tracks = tracksParsed,
                    lowConfidence = lowConfidence && tracksParsed.size < 2,
                )
                val tracks = persist(combined, source = "image", imagePaths = paths)
                _state.value = RecognizeUiState(
                    busy = false,
                    previewPaths = paths,
                    batchId = tracks.firstOrNull()?.batchId,
                    tracks = tracks,
                    lowConfidence = combined.lowConfidence,
                    batchLevel = savedBatchLevel(),
                )
                startInsertedMatches(tracks, screenshot = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Recognize", "image pipeline failed at $phase: ${e.message ?: e.javaClass.simpleName}")
                _state.value = RecognizeUiState(
                    busy = false,
                    previewPaths = _state.value.previewPaths,
                    failure = phase,
                )
            } finally {
                loaded.forEach { item ->
                    runCatching { item.bitmap?.let { if (!it.isRecycled) it.recycle() } }
                }
            }
        }
    }

    private fun trackKey(track: ParsedTrack): String =
        ChineseText.simplify(track.title.trim().lowercase()) + "|" +
            ChineseText.simplify(track.artist.trim().lowercase())

    fun retry() {
        val paths = _state.value.previewPaths
        if (paths.isEmpty()) return
        recognizeFiles(paths)
    }

    // ---- matching ----

    private fun cancelMatches() {
        matchJobs.values.forEach { it.cancel() }
        matchJobs.clear()
        if (_state.value.matchingIds.isNotEmpty()) {
            _state.value = _state.value.copy(matchingIds = emptySet())
        }
    }

    // persist() has already inserted these exact rows as pending in one transaction.
    // Publish one ID set instead of copying the entire track list and writing each row again.
    private fun startInsertedMatches(tracks: List<TrackEntity>, screenshot: Boolean = false) {
        _state.value = _state.value.copy(matchingIds = tracks.mapTo(LinkedHashSet()) { it.id })
        for (track in tracks) launchMatch(track, writePending = false, screenshot = screenshot)
    }

    private fun startMatch(trackId: String) {
        val current = _state.value.tracks.firstOrNull { it.id == trackId } ?: return
        matchJobs.remove(trackId)?.cancel()
        val pending = current.copy(
            source = null,
            rid = null,
            candidatesJson = null,
            status = TRACK_STATUS_PENDING,
        )
        _state.value = _state.value.copy(
            tracks = _state.value.tracks.map { if (it.id == trackId) pending else it },
            matchingIds = _state.value.matchingIds + trackId,
        )
        launchMatch(pending, writePending = true)
    }

    private fun launchMatch(pending: TrackEntity, writePending: Boolean, screenshot: Boolean = false) {
        val trackId = pending.id
        val job = scope.launch {
            try {
                if (writePending) withContext(Dispatchers.IO) { dao.updateTrack(pending) }
                val outcome = matchPermits.withPermit {
                    withContext(Dispatchers.Default) {
                        val initial = matchService.match(pending.title, pending.artist)
                        val alias = if (screenshot) screenshotAlias(pending.title, pending.artist) else null
                        if (alias == null || initial.result.best != null || initial.errors.isNotEmpty()) initial
                        else matchService.match(alias, pending.artist)
                    }
                }
                applyMatch(trackId, outcome, screenshot)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                applyMatch(trackId, MatchOutcome(MatchResult()))
            }
        }
        matchJobs[trackId] = job
    }

    private suspend fun applyMatch(trackId: String, outcome: MatchOutcome, screenshot: Boolean = false) {
        val current = _state.value.tracks.firstOrNull { it.id == trackId } ?: return
        val result = outcome.result
        val resolved = if (screenshot) screenshotMatch(current.title, current.artist, result) else null
        val stats = statusKey(resolved?.status ?: result.status)
        val best = result.best
        val updated = if (best != null) {
            val desired = current.level?.takeIf { it.isNotBlank() } ?: _state.value.batchLevel
            val level = LevelPolicy.closestLevel(best.song.source, desired) ?: LevelPolicy.DEFAULT_LEVEL
            current.copy(
                title = resolved?.title ?: current.title,
                artist = resolved?.artist ?: current.artist.ifBlank { best.song.artist },
                source = best.song.source,
                rid = best.song.rid,
                level = level,
                candidatesJson = CandidateCodec.encode(result.candidates),
                status = stats,
            )
        } else {
            current.copy(
                source = null,
                rid = null,
                candidatesJson = CandidateCodec.encode(emptyList()),
                status = stats,
            )
        }
        _state.value = _state.value.copy(
            tracks = _state.value.tracks.map { if (it.id == trackId) updated else it },
            selectedIds = selectionAfterMatch(_state.value.selectedIds, trackId, stats),
            matchingIds = _state.value.matchingIds - trackId,
        )
        matchJobs.remove(trackId)
        AppLogger.d("Match", "${updated.title} - ${updated.artist} => $stats")
        withContext(Dispatchers.IO) { dao.updateTrack(updated) }
    }

    fun toggle(id: String) {
        val current = _state.value
        val next = current.selectedIds.toMutableSet().apply {
            if (!add(id)) remove(id)
        }
        _state.value = current.copy(selectedIds = next)
    }

    fun toggleSelectAll() {
        val current = _state.value
        val next = if (current.allSelected) emptySet() else current.tracks.map { it.id }.toSet()
        _state.value = current.copy(selectedIds = next)
    }

    /** Selects every song that was not selected, and deselects the ones that were. */
    fun invertSelection() {
        val current = _state.value
        if (current.tracks.isEmpty()) return
        val all = current.tracks.map { it.id }.toSet()
        _state.value = current.copy(selectedIds = all - current.selectedIds)
    }

    /**
     * Keeps only songs that have never been downloaded selected. A song counts as downloaded
     * when the same title + artist finished on any source, not only the matched one.
     */
    fun selectOnlyUndownloaded() {
        scope.launch {
            val completed = withContext(Dispatchers.IO) { downloadEngine.downloadedIndex() }
            val current = _state.value
            val undownloaded = current.tracks.filter { track ->
                !completed.contains(track.source, track.rid, track.title, track.artist)
            }.map { it.id }.toSet()
            _state.value = current.copy(selectedIds = undownloaded)
            Toast.makeText(
                appContext,
                appContext.getString(R.string.recognize_only_undownloaded_selected, undownloaded.size),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun updateTrack(id: String, title: String, artist: String) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) return
        val current = _state.value
        val target = current.tracks.firstOrNull { it.id == id } ?: return
        val updated = target.copy(title = trimmedTitle, artist = artist.trim())
        _state.value = current.copy(
            tracks = current.tracks.map { if (it.id == id) updated else it },
        )
        // startMatch writes the edited row with the old match cleared.
        startMatch(id)
    }

    fun deleteTrack(id: String) {
        val current = _state.value
        val target = current.tracks.firstOrNull { it.id == id } ?: return
        matchJobs.remove(id)?.cancel()
        val remaining = current.tracks.filterNot { it.id == id }
        val clearEverything = remaining.isEmpty() && current.batchId != null
        _state.value = current.copy(
            tracks = remaining,
            selectedIds = current.selectedIds - id,
            matchingIds = current.matchingIds - id,
            precheck = if (clearEverything) null else current.precheck,
            batchId = if (clearEverything) null else current.batchId,
            previewPaths = if (clearEverything) emptyList() else current.previewPaths,
        )
        val batchId = current.batchId
        scope.launch(Dispatchers.IO) {
            dao.deleteTrack(target)
            if (clearEverything && batchId != null) dao.deleteBatch(batchId)
        }
    }

    // ---- batch actions (dock capsule) ----

    fun openBatchQualityDialog() {
        if (_state.value.selectedIds.isEmpty()) return
        _state.value = _state.value.copy(batchQualityDialog = true)
    }

    fun closeBatchQualityDialog() {
        _state.value = _state.value.copy(batchQualityDialog = false)
    }

    fun askDeleteSelected() {
        if (_state.value.selectedIds.isEmpty()) return
        _state.value = _state.value.copy(confirmDeleteSelected = true)
    }

    fun dismissDeleteSelected() {
        _state.value = _state.value.copy(confirmDeleteSelected = false)
    }

    /** Removes every selected track from this result in one go. */
    fun deleteSelected() {
        val current = _state.value
        val ids = current.selectedIds
        if (ids.isEmpty()) return
        ids.forEach { matchJobs.remove(it)?.cancel() }
        precheckToken++
        precheckJob?.cancel()
        precheckJob = null
        val removed = current.tracks.filter { it.id in ids }
        val remaining = current.tracks.filterNot { it.id in ids }
        val clearEverything = remaining.isEmpty()
        _state.value = current.copy(
            tracks = remaining,
            selectedIds = emptySet(),
            matchingIds = current.matchingIds - ids,
            precheck = null,
            confirmDeleteSelected = false,
            batchQualityDialog = false,
            batchId = if (clearEverything) null else current.batchId,
            previewPaths = if (clearEverything) emptyList() else current.previewPaths,
            emptyResult = false,
            failure = null,
        )
        val batchId = current.batchId
        scope.launch(Dispatchers.IO) {
            dao.deleteTracks(removed)
            if (clearEverything && batchId != null) dao.deleteBatch(batchId)
        }
    }

    // ---- candidates & quality ----

    fun selectCandidate(trackId: String, candidate: MatchCandidate) {
        val current = _state.value.tracks.firstOrNull { it.id == trackId } ?: return
        matchJobs.remove(trackId)?.cancel()
        val song = candidate.song
        val desired = current.level?.takeIf { it.isNotBlank() } ?: _state.value.batchLevel
        val level = LevelPolicy.closestLevel(song.source, desired) ?: LevelPolicy.DEFAULT_LEVEL
        val existing = CandidateCodec.decode(current.candidatesJson)
            .filterNot { it.song.source == song.source && it.song.rid == song.rid }
        val updated = current.copy(
            title = song.name.ifBlank { current.title },
            artist = song.artist.ifBlank { current.artist },
            album = song.album.ifBlank { current.album },
            source = song.source,
            rid = song.rid,
            level = level,
            candidatesJson = CandidateCodec.encode(listOf(candidate) + existing),
            status = TRACK_STATUS_MATCHED,
        )
        _state.value = _state.value.copy(
            tracks = _state.value.tracks.map { if (it.id == trackId) updated else it },
            selectedIds = _state.value.selectedIds + trackId,
            matchingIds = _state.value.matchingIds - trackId,
        )
        scope.launch(Dispatchers.IO) { dao.updateTrack(updated) }
    }

    fun setTrackLevel(trackId: String, level: String) {
        val current = _state.value
        val track = current.tracks.firstOrNull { it.id == trackId } ?: return
        val source = track.source ?: return
        if (!LevelPolicy.supports(source, level)) return
        val updated = track.copy(level = level)
        _state.value = current.copy(
            tracks = current.tracks.map { if (it.id == trackId) updated else it },
        )
        scope.launch(Dispatchers.IO) { dao.updateTrack(updated) }
    }

    /**
     * Picks the quality inside the download-check sheet. [LevelPolicy.AUTO_LEVEL] re-checks
     * every song against its platform's highest playable level without changing the saved
     * batch quality; a concrete level updates the selected tracks as before.
     */
    fun setPrecheckLevel(level: String) {
        val current = _state.value
        val pre = current.precheck ?: return
        if (level == LevelPolicy.AUTO_LEVEL) {
            _state.value = current.copy(
                precheck = PrecheckUiState(tracks = pre.tracks, level = level, running = true),
            )
            runPrecheck(pre.tracks, levelOverride = level)
        } else {
            setBatchLevel(level)
        }
    }

    fun setBatchLevel(level: String) {
        val current = _state.value
        val chosen = current.tracks.filter { it.id in current.selectedIds && it.source != null }
        val updatedTracks = current.tracks.map { track ->
            if (track.id in current.selectedIds && track.source != null) track.copy(level = level) else track
        }
        _state.value = current.copy(batchLevel = level, tracks = updatedTracks)
        prefs.edit().putString(KEY_BATCH_LEVEL, level).apply()
        if (chosen.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                dao.updateTracks(chosen.map { it.copy(level = level) })
            }
        }
        val pre = current.precheck
        if (pre != null) {
            val snapshot = pre.tracks.map { it.copy(level = level) }
            _state.value = _state.value.copy(
                precheck = PrecheckUiState(tracks = snapshot, level = level, running = true),
            )
            runPrecheck(snapshot)
        }
    }

    suspend fun manualSearch(source: String, keyword: String): Result<List<SongItem>> {
        if (keyword.isBlank()) return Result.success(emptyList())
        return try {
            Result.success(matchService.searchPlatform(source, keyword).items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ---- playlist / song link / text import ----

    fun openImportDialog(initialText: String? = null, autoStart: Boolean = false, fileName: String = "") {
        val text = initialText?.trim().orEmpty()
        importJob?.cancel()
        importJob = null
        _state.value = _state.value.copy(
            importDialog = ImportDialogState(text = text, fileName = fileName.trim()),
        )
        if (autoStart && text.isNotEmpty()) startImport(text, fileName = fileName.trim())
    }

    fun closeImportDialog() {
        importJob?.cancel()
        importJob = null
        _state.value = _state.value.copy(importDialog = null)
    }

    /**
     * Parses pasted text or a picked file: share links go to [LinkImporter], anything else is
     * read as a plain song list / m3u playlist and each line is matched against the platforms.
     */
    fun startImport(
        text: String = _state.value.importDialog?.text.orEmpty(),
        fileName: String? = null,
    ) {
        val trimmed = text.trim()
        val dialog = _state.value.importDialog ?: return
        val name = (fileName ?: dialog.fileName).trim()
        if (trimmed.isEmpty()) {
            _state.value = _state.value.copy(
                importDialog = dialog.copy(text = trimmed, busy = false, result = null, failure = ImportFailure.NO_LINK),
            )
            return
        }
        importJob?.cancel()
        _state.value = _state.value.copy(
            importDialog = dialog.copy(
                text = trimmed,
                fileName = name,
                busy = true,
                progressDone = 0,
                progressTotal = 0,
                result = null,
                failure = null,
            ),
        )
        importJob = scope.launch {
            val started = SystemClock.elapsedRealtime()
            if (looksLikeLinkInput(trimmed)) {
                importLink(trimmed, started)
            } else {
                importText(trimmed, name, started)
            }
        }
    }

    private suspend fun importLink(trimmed: String, started: Long) {
        try {
            val playlist = withContext(Dispatchers.IO) { linkImporter.importFromText(trimmed) }
            val preview = previewFromImported(playlist)
            AppLogger.i(
                "Import",
                "imported ${playlist.platform.id} ${playlist.kind} songs=${preview.songs.size}/" +
                    "${playlist.totalCount} in ${SystemClock.elapsedRealtime() - started}ms",
            )
            updateImportDialog { it.copy(busy = false, result = preview, failure = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImportException) {
            AppLogger.i("Import", "import failed: ${e.failure} (${e.message})")
            updateImportDialog { it.copy(busy = false, result = null, failure = e.failure) }
        } catch (e: Throwable) {
            AppLogger.i("Import", "import error: ${e.javaClass.simpleName} (${e.message})")
            updateImportDialog { it.copy(busy = false, result = null, failure = ImportFailure.NETWORK) }
        }
    }

    private suspend fun importText(text: String, fileName: String, started: Long) {
        val parsed = withContext(Dispatchers.Default) {
            TextPlaylistParser.parse(text, fileName.ifBlank { null })
        }
        AppLogger.i(
            "Import",
            "text parsed songs=${parsed.songs.size}/${parsed.totalCount} title=${parsed.title.ifBlank { "-" }} " +
                "in ${SystemClock.elapsedRealtime() - started}ms",
        )
        if (parsed.songs.isEmpty()) {
            updateImportDialog { it.copy(busy = false, result = null, failure = ImportFailure.EMPTY) }
            return
        }
        updateImportDialog { it.copy(progressTotal = parsed.songs.size, progressDone = 0) }
        val matched = arrayOfNulls<SongItem>(parsed.songs.size)
        val done = AtomicInteger(0)
        try {
            coroutineScope {
                val permits = Semaphore(TEXT_IMPORT_CONCURRENCY)
                parsed.songs.mapIndexed { index, song ->
                    async {
                        permits.withPermit {
                            val outcome = try {
                                withContext(Dispatchers.Default) { matchService.match(song.title, song.artist) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                            matched[index] = confidentMatchSong(outcome)
                            val count = done.incrementAndGet()
                            updateImportDialog { it.copy(progressDone = count) }
                        }
                    }
                }.awaitAll()
            }
        } catch (e: CancellationException) {
            throw e
        }
        val preview = previewFromText(parsed, matched.toList(), fileName.ifBlank { null })
        if (preview.songs.isEmpty()) {
            AppLogger.i("Import", "text matched 0/${parsed.songs.size}, nothing to import")
            updateImportDialog { it.copy(busy = false, result = null, failure = ImportFailure.NO_MATCH) }
            return
        }
        AppLogger.i(
            "Import",
            "text matched songs=${preview.songs.size}/${parsed.songs.size} skipped=${preview.skippedCount} " +
                "in ${SystemClock.elapsedRealtime() - started}ms",
        )
        updateImportDialog { it.copy(busy = false, result = preview, failure = null) }
    }

    /** Merges the previewed playlist into the current recognise list, replacing it or appending new songs. */
    fun applyImport(mode: ImportApplyMode) {
        val current = _state.value
        val preview = current.importDialog?.result ?: return
        if (preview.songs.isEmpty()) return
        importJob?.cancel()
        importJob = null
        precheckToken++
        precheckJob?.cancel()
        precheckJob = null
        if (mode == ImportApplyMode.REPLACE) cancelMatches()
        val snapshotBatchId = current.batchId
        val snapshotTracks = current.tracks
        val snapshotSelected = current.selectedIds
        val batchLevel = current.batchLevel
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    persistImported(preview, mode, snapshotBatchId, snapshotTracks, snapshotSelected, batchLevel)
                }
                val latest = _state.value
                val replaced = mode == ImportApplyMode.REPLACE
                _state.value = latest.copy(
                    importDialog = null,
                    batchId = outcome.batchId,
                    tracks = outcome.tracks,
                    selectedIds = outcome.selectedIds,
                    matchingIds = if (replaced) emptySet() else latest.matchingIds,
                    previewPaths = if (replaced) emptyList() else latest.previewPaths,
                    precheck = null,
                    confirmDeleteSelected = false,
                    batchQualityDialog = false,
                    failure = null,
                    emptyResult = false,
                    lowConfidence = false,
                    busy = false,
                )
                val message = if (outcome.added > 0) {
                    appContext.getString(R.string.import_done, outcome.added)
                } else {
                    appContext.getString(R.string.import_nothing_new)
                }
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                AppLogger.i(
                    "Import",
                    "${if (replaced) "replace" else "append"} ${preview.platformId}: " +
                        "added=${outcome.added}, skipped=${outcome.skipped}, total=${outcome.tracks.size}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Import", "apply failed: ${e.message ?: e.javaClass.simpleName}")
                Toast.makeText(appContext, R.string.import_error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---- 我的歌单 (saved playlists) ----

    /** Saves the preview currently shown in the import dialog under [title]. */
    fun saveCurrentPreview(title: String) {
        val preview = _state.value.importDialog?.result ?: return
        if (preview.songs.isEmpty() || preview.saved) return
        scope.launch {
            try {
                val entity = withContext(Dispatchers.IO) {
                    savedPlaylists.save(
                        title = title,
                        platform = preview.platformId,
                        kind = if (preview.kind == ImportKind.TRACK) "track" else "playlist",
                        coverUrl = preview.coverUrl,
                        sourceUrl = preview.sourceUrl,
                        songs = preview.songs,
                    )
                }
                updateImportDialog { dialog ->
                    dialog.copy(
                        result = dialog.result?.copy(savedId = entity.id, savedTitle = entity.title),
                    )
                }
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.playlist_saved, entity.songCount),
                    Toast.LENGTH_SHORT,
                ).show()
                AppLogger.i(
                    "Playlist",
                    "saved platform=${entity.platform} songs=${entity.songCount} title=${entity.title}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Playlist", "save failed: ${e.message ?: e.javaClass.simpleName}")
                Toast.makeText(appContext, R.string.playlist_save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openSavedPlaylists() {
        _state.value = _state.value.copy(savedPlaylistsOpen = true)
    }

    fun closeSavedPlaylists() {
        _state.value = _state.value.copy(savedPlaylistsOpen = false)
    }

    /**
     * Opens a saved playlist as a detail page shaped like the recognise results: the songs
     * become a working track list with selection, preview, quality and download actions.
     * The current recognise session is kept aside and restored when the page closes.
     */
    fun openSavedPlaylist(id: String) {
        scope.launch {
            val entity = withContext(Dispatchers.IO) { savedPlaylists.byId(id) }
            if (entity == null) {
                Toast.makeText(appContext, R.string.playlist_missing, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val songs = withContext(Dispatchers.IO) { savedPlaylists.decodeSongs(entity) }
            if (songs.isEmpty()) {
                Toast.makeText(appContext, R.string.import_error_empty, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val current = _state.value
            if (current.busy || current.openedPlaylist != null) return@launch
            playlistReturn = PlaylistReturnState(
                tracks = current.tracks,
                selectedIds = current.selectedIds,
                matchingIds = current.matchingIds,
                batchId = current.batchId,
                batchLevel = current.batchLevel,
                previewPaths = current.previewPaths,
                lowConfidence = current.lowConfidence,
                emptyResult = current.emptyResult,
                failure = current.failure,
            )
            job?.cancel()
            job = null
            importJob?.cancel()
            importJob = null
            precheckToken++
            precheckJob?.cancel()
            precheckJob = null
            cancelMatches()
            val tracks = songsToTracks(
                songs = songs,
                batchId = "playlist:${entity.id}",
                batchLevel = current.batchLevel,
                startAt = System.currentTimeMillis(),
            )
            _state.value = _state.value.copy(
                openedPlaylist = OpenedPlaylist(entity.id, entity.title, tracks.size),
                tracks = tracks,
                selectedIds = tracks.map { it.id }.toSet(),
                matchingIds = emptySet(),
                batchId = null,
                previewPaths = emptyList(),
                lowConfidence = false,
                failure = null,
                emptyResult = false,
                busy = false,
                precheck = null,
                batchQualityDialog = false,
                confirmDeleteSelected = false,
                confirmDownloadDuplicates = null,
                importDialog = null,
                savedPlaylistsOpen = false,
            )
            AppLogger.i("Playlist", "open saved songs=${tracks.size} platform=${entity.platform}")
        }
    }

    /** Closes the saved-playlist detail page and restores the recognise session behind it. */
    fun closePlaylistDetail() {
        val current = _state.value
        if (current.openedPlaylist == null) return
        cancelMatches()
        precheckToken++
        precheckJob?.cancel()
        precheckJob = null
        val snapshot = playlistReturn
        playlistReturn = null
        if (snapshot == null) {
            _state.value = current.copy(
                openedPlaylist = null,
                tracks = emptyList(),
                selectedIds = emptySet(),
                matchingIds = emptySet(),
                batchId = null,
                previewPaths = emptyList(),
                lowConfidence = false,
                failure = null,
                emptyResult = false,
                busy = false,
                precheck = null,
                batchQualityDialog = false,
                confirmDeleteSelected = false,
                confirmDownloadDuplicates = null,
                savedPlaylistsOpen = true,
            )
            return
        }
        _state.value = _state.value.copy(
            openedPlaylist = null,
            tracks = snapshot.tracks,
            selectedIds = snapshot.selectedIds,
            matchingIds = snapshot.matchingIds,
            batchId = snapshot.batchId,
            batchLevel = snapshot.batchLevel,
            previewPaths = snapshot.previewPaths,
            lowConfidence = snapshot.lowConfidence,
            emptyResult = snapshot.emptyResult,
            failure = snapshot.failure,
            busy = false,
            precheck = null,
            batchQualityDialog = false,
            confirmDeleteSelected = false,
            confirmDownloadDuplicates = null,
            savedPlaylistsOpen = true,
        )
        val pendingIds = snapshot.matchingIds
        if (pendingIds.isNotEmpty()) {
            val pending = snapshot.tracks.filter { it.id in pendingIds }
            if (pending.isNotEmpty()) startInsertedMatches(pending)
        }
    }

    /** Re-fetches the share link of a saved playlist and replaces its stored songs. */
    fun refreshSavedPlaylist(id: String) {
        val current = _state.value
        val entity = _savedPlaylists.value.firstOrNull { it.id == id } ?: return
        val url = entity.sourceUrl.trim()
        if (url.isEmpty() || id in current.refreshingPlaylistIds) return
        _state.value = current.copy(refreshingPlaylistIds = current.refreshingPlaylistIds + id)
        scope.launch {
            try {
                val playlist = withContext(Dispatchers.IO) { linkImporter.importFromUrl(url) }
                val songs = freshImportedSongs(emptySet(), playlist.songs)
                if (songs.isEmpty()) {
                    Toast.makeText(appContext, R.string.import_error_empty, Toast.LENGTH_SHORT).show()
                } else {
                    withContext(Dispatchers.IO) {
                        savedPlaylists.updateContent(
                            id = id,
                            defaultTitle = playlist.title,
                            coverUrl = playlist.coverUrl,
                            sourceUrl = url,
                            songs = songs,
                        )
                    }
                    Toast.makeText(
                        appContext,
                        appContext.getString(R.string.playlist_refreshed, songs.size),
                        Toast.LENGTH_SHORT,
                    ).show()
                    AppLogger.i("Playlist", "refreshed songs=${songs.size} platform=${entity.platform}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImportException) {
                AppLogger.i("Playlist", "refresh failed: ${e.failure} (${e.message})")
                Toast.makeText(appContext, importFailureRes(e.failure), Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                AppLogger.i("Playlist", "refresh error: ${e.javaClass.simpleName} (${e.message})")
                Toast.makeText(appContext, R.string.import_error_network, Toast.LENGTH_SHORT).show()
            } finally {
                _state.value = _state.value.copy(
                    refreshingPlaylistIds = _state.value.refreshingPlaylistIds - id,
                )
            }
        }
    }

    /**
     * On app start, silently re-fetch every link-backed playlist so its songs are fresh.
     * Text playlists (no sourceUrl) are skipped. Failures are swallowed — startup must
     * never be blocked by a playlist refresh. Uses the same refresh state as manual
     * refresh so the UI shows the busy indicator without a separate mechanism.
     */
    private fun autoRefreshSavedPlaylists(list: List<SavedPlaylistEntity>) {
        val linkPlaylists = list.filter { it.sourceUrl.isNotBlank() }
        if (linkPlaylists.isEmpty()) return
        scope.launch {
            for (entity in linkPlaylists) {
                val id = entity.id
                val current = _state.value
                if (id in current.refreshingPlaylistIds) continue
                _state.value = current.copy(refreshingPlaylistIds = current.refreshingPlaylistIds + id)
                try {
                    val playlist = withContext(Dispatchers.IO) {
                        linkImporter.importFromUrl(entity.sourceUrl)
                    }
                    val songs = freshImportedSongs(emptySet(), playlist.songs)
                    if (songs.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            savedPlaylists.updateContent(
                                id = id,
                                defaultTitle = playlist.title,
                                coverUrl = playlist.coverUrl,
                                sourceUrl = entity.sourceUrl,
                                songs = songs,
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Silent: startup auto-refresh is best-effort.
                } finally {
                    _state.value = _state.value.copy(
                        refreshingPlaylistIds = _state.value.refreshingPlaylistIds - id,
                    )
                }
            }
        }
    }

    fun renameSavedPlaylist(id: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) { savedPlaylists.rename(id, trimmed) }
                if (ok) {
                    Toast.makeText(appContext, R.string.playlist_renamed, Toast.LENGTH_SHORT).show()
                    AppLogger.i("Playlist", "renamed to $trimmed")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Playlist", "rename failed: ${e.message ?: e.javaClass.simpleName}")
                Toast.makeText(appContext, R.string.playlist_save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun deleteSavedPlaylist(id: String) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { savedPlaylists.delete(id) }
                Toast.makeText(appContext, R.string.playlist_deleted, Toast.LENGTH_SHORT).show()
                AppLogger.i("Playlist", "deleted")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e("Playlist", "delete failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private inline fun updateImportDialog(transform: (ImportDialogState) -> ImportDialogState) {
        val current = _state.value.importDialog ?: return
        val next = transform(current)
        _state.value = _state.value.copy(importDialog = next)
    }

    private data class ImportApplyResult(
        val tracks: List<TrackEntity>,
        val batchId: String?,
        val selectedIds: Set<String>,
        val added: Int,
        val skipped: Int,
    )

    private suspend fun persistImported(
        preview: ImportPreview,
        mode: ImportApplyMode,
        currentBatchId: String?,
        currentTracks: List<TrackEntity>,
        currentSelected: Set<String>,
        batchLevel: String,
    ): ImportApplyResult {
        val now = System.currentTimeMillis()
        val sourceTag = "import:${preview.platformId}"
        return when (mode) {
            ImportApplyMode.REPLACE -> {
                val batchId = UUID.randomUUID().toString()
                val created = songsToTracks(
                    freshImportedSongs(emptySet(), preview.songs),
                    batchId,
                    batchLevel,
                    now,
                )
                val batch = BatchEntity(
                    id = batchId,
                    source = sourceTag,
                    imagePath = null,
                    imagePaths = null,
                    createdAt = now,
                )
                database.withTransaction {
                    if (currentTracks.isNotEmpty()) dao.deleteTracks(currentTracks)
                    if (currentBatchId != null) dao.deleteBatch(currentBatchId)
                    dao.insertBatch(batch)
                    dao.insertTracks(created)
                }
                ImportApplyResult(
                    tracks = created,
                    batchId = batchId,
                    selectedIds = created.map { it.id }.toSet(),
                    added = created.size,
                    skipped = preview.songs.size - created.size,
                )
            }
            ImportApplyMode.APPEND -> {
                val fresh = freshImportedSongs(trackIdentityKeys(currentTracks), preview.songs)
                if (fresh.isEmpty()) {
                    return ImportApplyResult(currentTracks, currentBatchId, currentSelected, 0, preview.songs.size)
                }
                val batchId = currentBatchId ?: UUID.randomUUID().toString()
                val startAt = maxOf(now, (currentTracks.maxOfOrNull { it.createdAt } ?: 0L) + 1)
                val created = songsToTracks(fresh, batchId, batchLevel, startAt)
                database.withTransaction {
                    if (currentBatchId == null) {
                        dao.insertBatch(
                            BatchEntity(
                                id = batchId,
                                source = sourceTag,
                                imagePath = null,
                                imagePaths = null,
                                createdAt = now,
                            ),
                        )
                    }
                    dao.insertTracks(created)
                }
                ImportApplyResult(
                    tracks = currentTracks + created,
                    batchId = batchId,
                    selectedIds = currentSelected + created.map { it.id },
                    added = created.size,
                    skipped = preview.songs.size - created.size,
                )
            }
        }
    }

    private fun songsToTracks(
        songs: List<SongItem>,
        batchId: String,
        batchLevel: String,
        startAt: Long,
    ): List<TrackEntity> = songs.mapIndexed { index, song ->
        val level = LevelPolicy.closestLevel(song.source, batchLevel) ?: LevelPolicy.DEFAULT_LEVEL
        TrackEntity(
            id = UUID.randomUUID().toString(),
            batchId = batchId,
            rawText = "${song.name} ${song.artist}".trim(),
            title = song.name,
            artist = song.artist,
            album = song.album,
            confidence = 1f,
            source = song.source,
            rid = song.rid,
            level = level,
            candidatesJson = CandidateCodec.encode(listOf(MatchCandidate(song = song, score = 1.0))),
            status = TRACK_STATUS_MATCHED,
            createdAt = startAt + index,
        )
    }

    // ---- precheck ----

    fun openPrecheck() {
        val current = _state.value
        val chosen = current.tracks.filter {
            it.id in current.selectedIds && it.source != null && !it.rid.isNullOrBlank()
        }
        if (chosen.isEmpty()) return
        val snapshot = chosen.map {
            val bestSong = CandidateCodec.decode(it.candidatesJson).firstOrNull()?.song
            PrecheckTrack(
                id = it.id,
                title = it.title,
                artist = it.artist,
                source = it.source!!,
                rid = it.rid!!,
                level = it.level?.takeIf { lvl -> lvl.isNotBlank() } ?: current.batchLevel,
                album = it.album,
                coverUrl = bestSong?.pic.orEmpty(),
            )
        }
        _state.value = current.copy(
            precheck = PrecheckUiState(
                tracks = snapshot,
                level = snapshot.map { it.level }.distinct().singleOrNull() ?: current.batchLevel,
                running = true,
            ),
        )
        runPrecheck(snapshot)
    }

    private fun runPrecheck(snapshot: List<PrecheckTrack>, levelOverride: String? = null) {
        precheckJob?.cancel()
        val token = ++precheckToken
        val requests = snapshot.map {
            PrecheckRequest(
                key = it.id,
                source = it.source,
                rid = it.rid,
                level = levelOverride ?: it.level,
                title = it.title,
                artist = it.artist,
            )
        }
        precheckJob = scope.launch {
            val initial = _state.value.precheck ?: return@launch
            _state.value = _state.value.copy(
                precheck = initial.copy(
                    running = true,
                    done = 0,
                    outcomes = emptyMap(),
                ),
            )
            val finalOutcomes = LinkedHashMap<String, PrecheckOutcome>()
            var lastUpdate = SystemClock.elapsedRealtime()
            precheckManager.precheck(requests, autoFallback = true) { done, _, outcome ->
                if (token != precheckToken) return@precheck
                finalOutcomes[outcome.key] = outcome
                // Cached results can arrive in one burst. The final state below is always published.
                val now = SystemClock.elapsedRealtime()
                if (done == requests.size || (done > 1 && now - lastUpdate < 100L)) return@precheck
                lastUpdate = now
                val pre = _state.value.precheck
                if (pre != null) {
                    _state.value = _state.value.copy(
                        precheck = pre.copy(
                            done = done,
                            outcomes = finalOutcomes.toMap(),
                        ),
                    )
                }
            }
            if (token != precheckToken) return@launch
            val pre = _state.value.precheck ?: return@launch
            _state.value = _state.value.copy(
                precheck = pre.copy(
                    running = false,
                    done = requests.size,
                    outcomes = finalOutcomes,
                ),
            )
            val available = finalOutcomes.values.count {
                it.state == com.mutesee.core.source.PrecheckState.Available
            }
            AppLogger.i(
                "Precheck",
                "finished: ${requests.size} tracks, available=$available, failed=${finalOutcomes.size - available}",
            )
        }
    }

    /**
     * UI entry for the check sheet's download button. Detects songs already downloaded
     * and asks whether to exclude them before actually queueing.
     */
    fun requestPrecheckDownload(onlyAvailable: Boolean) {
        scope.launch {
            val completed = withContext(Dispatchers.IO) { downloadEngine.downloadedIndex() }
            val pre = _state.value.precheck
            val duplicates = if (pre == null) 0 else pre.tracks.count { track ->
                val source = outcomeSource(pre, track)
                val rid = outcomeRid(pre, track)
                completed.contains(source, rid, track.title, track.artist)
            }
            if (duplicates > 0) {
                _state.value = _state.value.copy(confirmDownloadDuplicates = duplicates)
                pendingDownloadOnlyAvailable = onlyAvailable
            } else {
                downloadPrecheck(onlyAvailable, excludeDownloaded = false, completed = completed)
            }
        }
    }

    private var pendingDownloadOnlyAvailable: Boolean = true

    /** Confirmed dialog: exclude (true) or keep (false) the already-downloaded songs. */
    fun confirmDownloadDuplicates(exclude: Boolean) {
        val count = _state.value.confirmDownloadDuplicates ?: return
        _state.value = _state.value.copy(confirmDownloadDuplicates = null)
        val onlyAvailable = pendingDownloadOnlyAvailable
        scope.launch {
            val completed = withContext(Dispatchers.IO) { downloadEngine.downloadedIndex() }
            downloadPrecheck(onlyAvailable, excludeDownloaded = exclude, completed = completed)
        }
    }

    fun dismissDownloadDuplicates() {
        _state.value = _state.value.copy(confirmDownloadDuplicates = null)
    }

    private fun outcomeSource(pre: PrecheckUiState, track: PrecheckTrack): String =
        pre.outcomes[track.id]?.source?.takeIf { it.isNotBlank() } ?: track.source

    private fun outcomeRid(pre: PrecheckUiState, track: PrecheckTrack): String =
        pre.outcomes[track.id]?.rid?.takeIf { it.isNotBlank() } ?: track.rid

    /** Queues the songs shown in the check sheet: ready ones, or every song when trying all. */
    fun downloadPrecheck(
        onlyAvailable: Boolean,
        excludeDownloaded: Boolean = false,
        completed: DownloadedIndex = DownloadedIndex(),
    ) {
        val pre = _state.value.precheck ?: return
        if (pre.running) return
        // A double tap can fire twice before the sheet closes; take only the first one.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastDownloadDispatchAt < 600L) return
        lastDownloadDispatchAt = now
        val requests = ArrayList<DownloadRequest>()
        var switchedCount = 0
        var degradedCount = 0
        for (track in pre.tracks) {
            val outcome = pre.outcomes[track.id]
            if (excludeDownloaded) {
                val source = outcomeSource(pre, track)
                val rid = outcomeRid(pre, track)
                if (completed.contains(source, rid, track.title, track.artist)) continue
            }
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
                        level = outcome?.levelActual ?: track.level,
                        coverUrl = track.coverUrl,
                        expectedAvailable = false,
                    ),
                )
            }
        }
        val queued = downloadEngine.enqueue(requests)
        if (queued > 0) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.download_added, queued),
                Toast.LENGTH_SHORT,
            ).show()
            if (switchedCount > 0) {
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.download_switched_sources_toast, switchedCount),
                    Toast.LENGTH_LONG,
                ).show()
            }
            if (degradedCount > 0) {
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.download_degraded_songs_toast, degradedCount),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
        closePrecheck()
    }

    fun closePrecheck() {
        precheckToken++
        precheckJob?.cancel()
        precheckJob = null
        _state.value = _state.value.copy(precheck = null)
    }

    fun showNotice(notice: RecognizeNotice) {
        _state.value = _state.value.copy(notice = notice)
    }

    fun consumeNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    private fun batchPaths(batch: BatchEntity): List<String> {
        val joined = batch.imagePaths
        if (!joined.isNullOrBlank()) return joined.split("\n").filter { it.isNotBlank() }
        return listOfNotNull(batch.imagePath?.takeIf { it.isNotBlank() })
    }

    companion object {
        private const val MATCH_CONCURRENCY = 2
        private const val TEXT_IMPORT_CONCURRENCY = 3
        private const val PREFS_NAME = "recognize_prefs"
        private const val KEY_BATCH_LEVEL = "batch_level"
    }
}

/** Creates the recognise controller bound to the main screen's lifetime. */
@Composable
fun rememberRecognizeController(): RecognizeController {
    val context = androidx.compose.ui.platform.LocalContext.current
    val container = (context.applicationContext as ZeroApp).container
    val scope = rememberCoroutineScope()
    return remember(container) {
        RecognizeController(
            scope = scope,
            appContext = context.applicationContext,
            ocr = container.ocrEngine,
            database = container.recognizeDatabase,
            matchService = container.matchService,
            precheckManager = container.precheckManager,
            downloadEngine = container.downloadEngine,
            linkImporter = container.linkImporter,
            savedPlaylists = container.savedPlaylistRepository,
        )
    }
}
