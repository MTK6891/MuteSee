package com.mutesee.data.download

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.mutesee.R
import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.PrecheckRequest
import com.mutesee.core.source.PrecheckState
import com.mutesee.core.source.SongIdentity
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.feature.search.sourceShortNameRes
import com.mutesee.core.source.Lyrics
import com.mutesee.core.source.PrecheckManager
import com.mutesee.core.source.ResolveResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceEngine
import com.mutesee.core.source.SourceException
import com.mutesee.data.AppLogger
import com.mutesee.data.SettingsRepository
import com.mutesee.data.recognize.RecognizeDatabase
import com.mutesee.feature.downloads.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Owns the download queue: persists tasks in Room, resolves links with downgrade and one
 * 403 refresh, downloads with resume, verifies the container magic, writes tags and
 * lyrics/cover sidecars, and stores the result in Music/MuteSee or a SAF folder.
 */
class DownloadEngine(
    context: Context,
    database: RecognizeDatabase,
    private val settings: SettingsRepository,
    private val sourceEngine: SourceEngine,
    private val precheckManager: PrecheckManager,
    private val http: HttpFileDownloader = HttpFileDownloader(),
    private val coverFetcher: CoverFetcher = CoverFetcher(),
) {
    private val appContext = context.applicationContext
    private val dao = database.downloadDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMutex = Mutex()
    private val schedulerMutex = Mutex()
    private val activeJobs = HashMap<String, Job>()
    private var loaded = false

    private val _tasks = MutableStateFlow<List<DownloadTaskEntity>>(emptyList())
    val tasks: StateFlow<List<DownloadTaskEntity>> = _tasks.asStateFlow()

    /**
     * Set of `source:rid` keys that have at least one successfully completed download.
     * Used by the recognize batch to exclude / highlight songs already downloaded.
     */
    suspend fun completedKeys(): Set<String> {
        ensureLoaded()
        return _tasks.value
            .filter { it.status == DownloadStatus.COMPLETED }
            .map { "${it.source}:${it.rid}" }
            .toSet()
    }

    /**
     * Completed downloads indexed both by source track id and by cross-source song identity,
     * so a song grabbed on one platform also counts as downloaded when found on another.
     */
    suspend fun downloadedIndex(): DownloadedIndex {
        ensureLoaded()
        val done = _tasks.value.filter { it.status == DownloadStatus.COMPLETED }
        return DownloadedIndex(
            keys = done.map { "${it.source}:${it.rid}" }.toSet(),
            songs = done
                .filter { it.title.isNotBlank() && it.artist.isNotBlank() }
                .map { SongIdentity.key(it.title, it.artist) }
                .toSet(),
        )
    }

    /** Called once from Application.onCreate: resumes interrupted tasks if any. */
    fun recoverOnAppStart() {
        scope.launch {
            runCatching {
                ensureLoaded()
                val active = _tasks.value.count { DownloadStatus.isActive(it.status) }
                if (active > 0) {
                    AppLogger.i("Download", "recovering $active interrupted tasks")
                    DownloadService.start(appContext)
                }
            }
        }
    }

    /** Called by [DownloadService] when it starts or restarts. */
    suspend fun onServiceStarted() {
        ensureLoaded()
        schedule()
    }

    /** Appends songs to the queue. Returns how many tasks were created. */
    fun enqueue(requests: List<DownloadRequest>): Int {
        val valid = requests.filter { it.source.isNotBlank() && it.rid.isNotBlank() }
        if (valid.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val entities = valid.mapIndexed { index, request ->
            val stamp = now + index
            DownloadTaskEntity(
                id = UUID.randomUUID().toString(),
                title = request.title.ifBlank { "Unknown" },
                artist = request.artist,
                album = request.album,
                source = request.source,
                rid = request.rid,
                requestedLevel = request.level.ifBlank { LevelPolicy.DEFAULT_LEVEL },
                coverUrl = request.coverUrl,
                status = DownloadStatus.QUEUED,
                createdAt = stamp,
                updatedAt = stamp,
            )
        }
        scope.launch {
            ensureLoaded()
            runCatching { dao.insertAll(entities) }
                .onFailure { AppLogger.e("Download", "queue insert failed: ${it.message}") }
            _tasks.update { current -> mergeQueuedTasks(current, entities) }
            AppLogger.i("Download", "queued ${entities.size} tracks")
            DownloadService.start(appContext)
            schedule()
        }
        return entities.size
    }

    fun cancel(id: String) {
        scope.launch {
            ensureLoaded()
            val job = synchronized(activeJobs) { activeJobs.remove(id) }
            job?.cancel()
            job?.join()
            val task = dao.byId(id) ?: return@launch
            if (DownloadStatus.isPending(task.status)) {
                save(
                    task.copy(
                        status = DownloadStatus.CANCELED,
                        errorCode = DownloadError.CANCELED,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
            partFile(id).delete()
            schedule()
        }
    }

    /** Pauses a queued or running task; the partial file is kept so [resume] continues. */
    fun pause(id: String) {
        scope.launch {
            ensureLoaded()
            val task = dao.byId(id) ?: return@launch
            if (!DownloadStatus.isActive(task.status)) return@launch
            val job = synchronized(activeJobs) { activeJobs.remove(id) }
            job?.cancel()
            job?.join()
            val latest = dao.byId(id) ?: return@launch
            if (!DownloadStatus.isActive(latest.status)) {
                schedule()
                return@launch
            }
            val partBytes = partFile(id).takeIf { it.exists() }?.length() ?: 0L
            val paused = latest.copy(
                status = DownloadStatus.PAUSED,
                progressBytes = maxOf(latest.progressBytes, partBytes),
                updatedAt = System.currentTimeMillis(),
            )
            save(paused)
            AppLogger.i("Download", "${paused.title}: paused at $partBytes bytes")
            schedule()
        }
    }

    /** Resumes a paused task from its partial file. */
    fun resume(id: String) {
        scope.launch {
            ensureLoaded()
            val task = dao.byId(id) ?: return@launch
            if (task.status != DownloadStatus.PAUSED) return@launch
            save(
                task.copy(
                    status = DownloadStatus.QUEUED,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            AppLogger.i("Download", "${task.title}: resumed")
            DownloadService.start(appContext)
            schedule()
        }
    }

    fun retry(id: String) {
        scope.launch {
            ensureLoaded()
            val task = dao.byId(id) ?: return@launch
            if (task.status != DownloadStatus.FAILED && task.status != DownloadStatus.CANCELED) return@launch
            save(
                task.copy(
                    status = DownloadStatus.QUEUED,
                    progressBytes = 0L,
                    totalBytes = 0L,
                    errorCode = null,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            DownloadService.start(appContext)
            schedule()
        }
    }

    /**
     * Removes a finished (completed/failed/canceled) task from the list. When [deleteFile] is
     * true the saved audio file behind [DownloadTaskEntity.savedUri] is deleted as well.
     * Returns false when the file could not be deleted.
     */
    fun remove(id: String, deleteFile: Boolean = false, onFileDeleteFailed: (() -> Unit)? = null) {
        scope.launch {
            ensureLoaded()
            val task = dao.byId(id) ?: return@launch
            if (DownloadStatus.isPending(task.status)) return@launch
            if (deleteFile) {
                deleteSavedFile(task)?.let { error ->
                    AppLogger.w("Download", "${task.title}: delete saved file failed ($error)")
                    onFileDeleteFailed?.invoke()
                }
            }
            runCatching { dao.deleteById(id) }
            _tasks.update { list -> list.filterNot { it.id == id } }
        }
    }

    /** Removes every finished task from the list; saved files stay on disk. */
    fun clearHistory() {
        scope.launch {
            ensureLoaded()
            val finished = _tasks.value.filter { DownloadStatus.isFinished(it.status) }
            if (finished.isEmpty()) return@launch
            finished.forEach { runCatching { dao.deleteById(it.id) } }
            val pendingIds = _tasks.value.filter { DownloadStatus.isPending(it.status) }.map { it.id }.toSet()
            _tasks.update { list -> list.filter { it.id in pendingIds } }
        }
    }

    private suspend fun deleteSavedFile(task: DownloadTaskEntity): String? {
        val uri = task.savedUri?.takeIf { it.isNotBlank() } ?: return null
        return try {
            withContext(Dispatchers.IO) {
                appContext.contentResolver.delete(android.net.Uri.parse(uri), null, null)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
    }

    private suspend fun ensureLoaded() {
        stateMutex.withLock {
            if (loaded) return
            val all = runCatching { dao.all() }.getOrDefault(emptyList())
            val recovered = all.map { task ->
                if (task.status == DownloadStatus.DOWNLOADING) {
                    val reset = task.copy(
                        status = DownloadStatus.QUEUED,
                        updatedAt = System.currentTimeMillis(),
                    )
                    runCatching { dao.update(reset) }
                    reset
                } else {
                    task
                }
            }
            _tasks.value = recovered.sortedByDescending { it.createdAt }
            loaded = true
            // Drop temporary files left behind by tasks that are no longer pending (paused
            // tasks keep their partial file so they can resume later).
            val pendingIds = recovered.filter { DownloadStatus.isPending(it.status) }.map { it.id }.toSet()
            runCatching {
                File(appContext.cacheDir, "downloads").listFiles()?.forEach { file ->
                    if (file.name.substringBefore('.') !in pendingIds) file.delete()
                }
            }
        }
    }

    private suspend fun schedule() {
        schedulerMutex.withLock {
            val activeIds = synchronized(activeJobs) { activeJobs.keys.toSet() }
            val slots = MAX_CONCURRENT - activeIds.size
            if (slots <= 0) return
            // A just-launched job may still be queued in Room. Reserve room for those IDs too.
            val queued = runCatching { dao.queuedIds(slots + activeIds.size) }.getOrDefault(emptyList())
                .filter { it !in activeIds }
                .take(slots)
            for (id in queued) {
                val job = scope.launch { runTask(id) }
                synchronized(activeJobs) { activeJobs[id] = job }
                job.invokeOnCompletion {
                    synchronized(activeJobs) { activeJobs.remove(id) }
                    scope.launch { schedule() }
                }
            }
        }
    }

    private suspend fun runTask(id: String) {
        val original = dao.byId(id) ?: return
        if (original.status != DownloadStatus.QUEUED) return
        val startedAt = System.currentTimeMillis()
        val started = original.copy(
            status = DownloadStatus.DOWNLOADING,
            progressBytes = 0L,
            totalBytes = 0L,
            errorCode = null,
            errorMessage = null,
            updatedAt = startedAt,
        )
        save(started)
        val options = settings.settings.value.toDownloadOptions()
        val part = partFile(id)
        // Remove stale renamed media/cover/lyric temp files from an interrupted earlier run.
        runCatching {
            part.parentFile?.listFiles()?.forEach { file ->
                if (file.name.startsWith("$id.") && file.name != part.name) file.delete()
            }
        }
        val tempCover = File(part.parentFile, "$id.cover.jpg")
        val tempLrc = File(part.parentFile, "$id.lrc")
        var mediaFile: File? = null
        try {
            val requested = original.requestedLevel.ifBlank { LevelPolicy.DEFAULT_LEVEL }
            // Honour the chosen quality across sources: when the matched source cannot serve
            // the requested level, PrecheckManager looks up the same song on the other enabled
            // sources before we agree to drop a level. The task is rebound to the source that
            // can serve it, and the switch is announced with a Toast.
            var active = started
            var preferredStart: String? = null
            var pendingSwitchToast = false
            var degradedNotified = false
            if (requested != LevelPolicy.AUTO_LEVEL) {
                val outcome = runCatching {
                    precheckManager.precheck(
                        listOf(
                            PrecheckRequest(
                                key = id,
                                source = active.source,
                                rid = active.rid,
                                level = requested,
                                title = active.title,
                                artist = active.artist,
                            ),
                        ),
                        autoFallback = options.autoDowngrade,
                    ).firstOrNull()
                }.getOrNull()
                if (outcome != null && outcome.state == PrecheckState.Available) {
                    val switchedSource = outcome.source != active.source || outcome.rid != active.rid
                    if (switchedSource) {
                        active = active.copy(source = outcome.source, rid = outcome.rid)
                        save(active)
                    }
                    // No source can serve the chosen tier: say so now. A switch to another
                    // source is only announced once the file actually comes down at that tier,
                    // because the platform may still refuse the stream (403/400).
                    if (outcome.noSourceForLevel) {
                        notifyDegraded(requested, outcome.levelActual ?: requested)
                        degradedNotified = true
                    } else if (switchedSource) {
                        pendingSwitchToast = true
                    }
                    preferredStart = outcome.levelActual
                }
            }
            val chain = if (preferredStart != null) {
                LevelPolicy.downgradeChain(active.source, preferredStart)
                    .ifEmpty { listOf(preferredStart) }
            } else if (options.autoDowngrade) {
                LevelPolicy.downgradeChain(active.source, requested)
                    .ifEmpty { listOf(LevelPolicy.closestLevel(active.source, requested) ?: requested) }
            } else {
                listOf(LevelPolicy.closestLevel(active.source, requested) ?: requested)
            }.distinct()

            var lastError: DownloadException? = null
            var chosenLevel: String? = null
            var chosenDegraded = false
            var chosenFormat: AudioFormat? = null
            var chosenBytes = 0L
            var chosenUrl: String? = null
            levelLoop@ for (level in chain) {
                val resolved = try {
                    resolveLevel(active, level, requested)
                } catch (e: DownloadException) {
                    if (e.code == DownloadError.TIMEOUT || e.code == DownloadError.NETWORK) throw e
                    lastError = e
                    val suffix = if (level != chain.last()) ", trying lower" else ""
                    AppLogger.w("Download", "${original.title}: level $level unavailable (${e.code})$suffix")
                    continue@levelLoop
                }
                try {
                    var current = resolved.result
                    var refreshed = false
                    var resumeLogged = false
                    while (true) {
                        try {
                            http.download(current.url, current.headers, part) { progress ->
                                if (!resumeLogged && progress.resumedFrom > 0L) {
                                    resumeLogged = true
                                    AppLogger.i(
                                        "Download",
                                        "${original.title}: resuming from ${progress.resumedFrom} bytes",
                                    )
                                }
                                publishProgress(id, progress)
                            }
                            break
                        } catch (e: DownloadException) {
                            if (e.code == DownloadError.HTTP_403 && !refreshed) {
                                refreshed = true
                                AppLogger.w("Download", "${original.title}: link returned 403, refreshing")
                                precheckManager.invalidate(active.source, active.rid, level)
                                sourceEngine.evictResolve(active.source, active.rid, level)
                                current = try {
                                    sourceEngine.resolve(active.source, active.rid, level)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: SourceException) {
                                    throw DownloadException(
                                        e.code ?: DownloadError.NETWORK,
                                        e.message ?: "refresh failed",
                                        e,
                                    )
                                }
                                if (current.url.isBlank()) {
                                    throw DownloadException(DownloadError.NO_RESOURCE, "empty link after refresh")
                                }
                                continue
                            }
                            throw e
                        }
                    }
                    val bytes = part.length()
                    if (bytes <= 0L) throw DownloadException(DownloadError.EMPTY, "empty file")
                    val sniffed = AudioMagic.sniff(part)
                        ?: throw DownloadException(DownloadError.INVALID_AUDIO, "unrecognized audio header")
                    val estimatedMs = AudioDuration.estimateMs(part, sniffed)
                    if (isPreview(estimatedMs, current.duration)) {
                        AppLogger.w(
                            "Download",
                            "${original.title}: level $level returned a ${estimatedMs / 1000}s preview, trying lower",
                        )
                        throw DownloadException(DownloadError.PREVIEW, "preview stream (${estimatedMs / 1000}s)")
                    }
                    val renamed = File(part.parentFile, "$id.${sniffed.extension}")
                    if (renamed.exists()) renamed.delete()
                    if (!part.renameTo(renamed)) {
                        part.copyTo(renamed, overwrite = true)
                        part.delete()
                    }
                    mediaFile = renamed
                    chosenLevel = level
                    chosenDegraded = resolved.degraded
                    chosenFormat = sniffed
                    chosenBytes = bytes
                    chosenUrl = current.url
                    break@levelLoop
                } catch (e: DownloadException) {
                    if (e.code == DownloadError.TIMEOUT || e.code == DownloadError.NETWORK || e.code == DownloadError.STORAGE) {
                        throw e
                    }
                    part.delete()
                    lastError = e
                    val suffix = if (level != chain.last()) ", trying lower" else ""
                    AppLogger.w("Download", "${original.title}: level $level failed (${e.code})$suffix")
                }
            }
            val format = chosenFormat
            val level = chosenLevel
            val file = mediaFile
            if (format == null || level == null || file == null) {
                throw lastError ?: DownloadException(DownloadError.NO_RESOURCE, "no playable level")
            }
            val degraded = chosenDegraded
            val downloadedBytes = chosenBytes
            // Tell the user the truth about the file that is actually being saved:
            // either it came from another source at the chosen tier, or it is a lower tier.
            // Tiers compare by rank so another platform's name for the same tier
            // (Master / jymaster) counts as kept, not degraded.
            if (requested != LevelPolicy.AUTO_LEVEL) {
                if (LevelPolicy.tier(level) < LevelPolicy.tier(requested)) {
                    if (!degradedNotified) {
                        notifyDegraded(requested, level)
                        degradedNotified = true
                    }
                } else if (pendingSwitchToast) {
                    notifySwitched(active.title, original.source, active.source, requested)
                    pendingSwitchToast = false
                }
            }
            save(
                started.copy(
                    actualLevel = level,
                    degraded = degraded,
                    directUrl = if (options.saveDirectUrl) chosenUrl else null,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            AppLogger.i(
                "Download",
                "${original.title} - ${original.artist}: link ready ${active.source}/${active.rid} " +
                    "level=$level" + if (degraded) " (degraded from ${original.requestedLevel})" else "",
            )

            val song = SongItem(
                source = active.source,
                rid = active.rid,
                name = original.title,
                artist = original.artist,
                album = original.album,
                pic = original.coverUrl,
            )
            var lyrics: Lyrics? = null
            if (options.embedLyrics || options.saveLyricFile) {
                lyrics = try {
                    sourceEngine.fetchLyrics(song, verbatim = options.wantVerbatim)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w("Download", "${original.title}: lyrics lookup failed (${e.message})")
                    null
                }
            }
            // Word-level lyrics are serialized as enhanced LRC; line-synced use the old path.
            val lyricText = if (lyrics?.verbatim == true) {
                com.mutesee.core.source.VerbatimLyrics.toEnhancedLrc(
                    com.mutesee.core.source.VerbatimLyrics.Parsed(
                        lines = lyrics.lines,
                        translatedLines = lyrics.translatedLines,
                    ),
                    withTranslation = options.lyricsWithTranslation,
                )
            } else {
                LyricFormatter.format(lyrics, options.lyricsWithTranslation)
            }

            // Best-effort extra tags (date, track/disc, composer, lyricist...). Never blocks download.
            val meta = if (options.enrichTags) {
                try {
                    sourceEngine.fetchTrackMeta(song)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w("Download", "${original.title}: tag metadata lookup failed (${e.message})")
                    com.mutesee.core.source.TrackMeta()
                }
            } else {
                com.mutesee.core.source.TrackMeta()
            }

            val translated = options.lyricsWithTranslation && lyrics?.hasTranslation == true
            val coverUrlWithQuality = coverUrlForQuality(original.coverUrl, options.coverQuality)
            val coverEdge = coverEdgeForQuality(options.coverQuality)
            var coverBytes: ByteArray? = null
            if ((options.embedCover || options.saveCoverFile) && coverUrlWithQuality.isNotBlank()) {
                coverBytes = coverFetcher.fetch(coverUrlWithQuality, edgeOverride = coverEdge)
                if (coverBytes == null && coverUrlWithQuality != original.coverUrl) {
                    // Retry with the original URL when the quality-rewritten one fails.
                    coverBytes = coverFetcher.fetch(original.coverUrl, edgeOverride = coverEdge)
                }
                if (coverBytes == null) {
                    AppLogger.w("Download", "${original.title}: cover fetch failed")
                }
            }

            if ((options.embedLyrics && lyricText != null) || (options.embedCover && coverBytes != null) ||
                (!meta.isEmpty)
            ) {
                val tagError = AudioTagger.write(
                    file = file,
                    title = original.title,
                    artist = original.artist,
                    album = original.album,
                    lyrics = if (options.embedLyrics) lyricText else null,
                    coverJpeg = if (options.embedCover) coverBytes else null,
                    meta = meta,
                )
                if (tagError != null) {
                    AppLogger.w("Download", "${original.title}: tag write failed ($tagError)")
                }
            }

            val saved = withContext(Dispatchers.IO) {
                val destination = destinationFor(appContext, options)
                val base = DownloadNaming.baseName(original.title, original.artist, options.namingPreset)
                val audioName = DownloadNaming.chooseName(
                    base = base,
                    extension = format.extension,
                    overwrite = options.overwriteExisting,
                ) { candidate -> destination.isTaken(candidate) }
                val written = ArrayList<SavedFile>()
                try {
                    val audio = destination.writeAudio(
                        displayName = audioName,
                        mimeType = format.mimeType,
                        source = file,
                        overwrite = options.overwriteExisting,
                    )
                    written += audio
                    var sidecars = 0
                    var skipped = 0
                    if (options.saveLyricFile && lyricText != null) {
                        tempLrc.writeText(lyricText, Charsets.UTF_8)
                        val lrc = destination.writeSidecar(
                            displayName = DownloadNaming.lrcName(audioName),
                            mimeType = "application/octet-stream",
                            source = tempLrc,
                            overwrite = options.overwriteExisting,
                        )
                        if (lrc != null) {
                            written += lrc
                            sidecars++
                        } else {
                            skipped++
                        }
                    }
                    if (options.saveCoverFile && coverBytes != null) {
                        tempCover.writeBytes(coverBytes)
                        val jpg = destination.writeSidecar(
                            displayName = DownloadNaming.coverName(audioName),
                            mimeType = "image/jpeg",
                            source = tempCover,
                            overwrite = options.overwriteExisting,
                        )
                        if (jpg != null) {
                            written += jpg
                            sidecars++
                        } else {
                            skipped++
                        }
                    }
                    SaveOutcome(audio, sidecars, skipped, destination.location)
                } catch (e: Throwable) {
                    written.asReversed().forEach { destination.delete(it) }
                    throw e
                }
            }
            coroutineContext.ensureActive()
            val audio = saved.audio
            val sidecars = saved.sidecars
            val skippedSidecars = saved.skipped
            val location = saved.location
            val latest = dao.byId(id) ?: started
            if (latest.status == DownloadStatus.CANCELED) return
            file.delete()
            tempCover.delete()
            tempLrc.delete()
            val doneAt = System.currentTimeMillis()
            val completed = latest.copy(
                status = DownloadStatus.COMPLETED,
                progressBytes = downloadedBytes,
                totalBytes = downloadedBytes,
                actualLevel = level,
                degraded = degraded,
                fileName = audio.displayName,
                savedUri = audio.uri,
                errorCode = null,
                errorMessage = null,
                lyricProvider = lyrics?.provider,
                hasLyrics = lyricText != null,
                translatedLyrics = translated,
                updatedAt = doneAt,
                completedAt = doneAt,
            )
            save(completed)
            if (skippedSidecars > 0) {
                AppLogger.w(
                    "Download",
                    "${original.title}: sidecar files skipped under MediaStore (Android 11+ needs a SAF download folder)",
                )
            }
            AppLogger.i(
                "Download",
                "${original.title} - ${original.artist}: saved $location/${audio.displayName} " +
                    "($downloadedBytes bytes, format=${format.extension}, level=$level" +
                    (if (degraded) ", degraded" else "") +
                    ", lyrics=${lyrics?.provider ?: "none"}" +
                    (if (translated) "+translation" else "") +
                    ", cover=${if (coverBytes != null) "yes" else "no"}, sidecars=$sidecars" +
                    (if (skippedSidecars > 0) ", sidecarsSkipped=$skippedSidecars (needs SAF folder)" else ""),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadException) {
            runCatching { mediaFile?.delete() }
            tempCover.delete()
            tempLrc.delete()
            failTask(id, e.code, e.message ?: e.code)
        } catch (e: Throwable) {
            runCatching { mediaFile?.delete() }
            tempCover.delete()
            tempLrc.delete()
            failTask(id, DownloadError.UNKNOWN, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun publishProgress(id: String, progress: HttpFileDownloader.Progress) {
        val now = System.currentTimeMillis()
        val reportedTotal = if (progress.totalBytes > 0) progress.totalBytes else 0L
        val reportedBytes = if (reportedTotal > 0) {
            progress.bytes.coerceAtMost(reportedTotal)
        } else {
            progress.bytes
        }
        _tasks.update { list ->
            val index = list.indexOfFirst { it.id == id }
            if (index < 0 || list[index].status != DownloadStatus.DOWNLOADING) return@update list
            val task = list[index]
            val total = if (reportedTotal > 0) reportedTotal else task.totalBytes
            if (task.progressBytes == reportedBytes && task.totalBytes == total) return@update list
            ArrayList(list).apply {
                this[index] = task.copy(progressBytes = reportedBytes, totalBytes = total, updatedAt = now)
            }
        }
    }

    private fun labelForSource(source: String): String =
        sourceShortNameRes(source)?.let { appContext.getString(it) }
            ?: SourceConfig.source(source)?.name
            ?: source

    private fun labelForLevel(level: String): String =
        levelLabelRes(level)?.let { appContext.getString(it) } ?: levelFallbackName(level)

    private fun showToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Tells the user their chosen quality was kept by downloading from another source. */
    private fun notifySwitched(title: String, fromSource: String, toSource: String, requested: String) {
        runCatching {
            val text = appContext.getString(
                R.string.download_switched_source_toast,
                title,
                labelForSource(fromSource),
                labelForLevel(requested),
                labelForSource(toSource),
            )
            AppLogger.i("Download", "quality switch: $text")
            showToast(text)
        }
    }

    /** Tells the user no source could supply the chosen level and a lower one is used. */
    private fun notifyDegraded(requested: String, actual: String) {
        runCatching {
            val text = appContext.getString(
                R.string.download_level_degraded_toast,
                labelForLevel(requested),
                labelForLevel(actual),
            )
            AppLogger.i("Download", text)
            showToast(text)
        }
    }

    private fun isPreview(estimatedMs: Long, expectedSeconds: Long?): Boolean {
        if (estimatedMs <= 0L) return false
        if (expectedSeconds != null && expectedSeconds > 0L) {
            return estimatedMs * 2L < expectedSeconds * 1000L
        }
        return estimatedMs < 20_000L
    }

    private suspend fun resolveLevel(
        task: DownloadTaskEntity,
        level: String,
        requested: String,
    ): Resolution {
        val resolved = try {
            precheckManager.cached(task.source, task.rid, level)
                ?: sourceEngine.resolve(task.source, task.rid, level)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceException) {
            val code = when {
                e.code == "ENCRYPTED" -> DownloadError.ENCRYPTED
                e.code.orEmpty().contains("NO_RESOURCE") || e.code.orEmpty().contains("NOT_FOUND") ->
                    DownloadError.NO_RESOURCE
                e.code == "TIMEOUT" -> DownloadError.TIMEOUT
                e.code == "NETWORK" -> DownloadError.NETWORK
                else -> e.code ?: "RESOLVE_FAILED"
            }
            throw DownloadException(code, e.message ?: "resolve failed", e)
        } catch (e: Exception) {
            throw DownloadException("RESOLVE_FAILED", e.message ?: "resolve failed", e)
        }
        if (resolved.needDecrypt || resolved.playbackMode.equals("local", ignoreCase = true)) {
            throw DownloadException(DownloadError.ENCRYPTED, "encrypted level $level")
        }
        if (resolved.url.isBlank()) {
            throw DownloadException(DownloadError.NO_RESOURCE, "empty link at $level")
        }
        return Resolution(
            resolved,
            level,
            degraded = requested != LevelPolicy.AUTO_LEVEL &&
                LevelPolicy.tier(level) < LevelPolicy.tier(requested),
        )
    }

    private data class SaveOutcome(
        val audio: SavedFile,
        val sidecars: Int,
        val skipped: Int,
        val location: String,
    )

    private data class Resolution(
        val result: ResolveResult,
        val level: String,
        val degraded: Boolean,
    )

    private suspend fun failTask(id: String, code: String, message: String) {
        val current = runCatching { dao.byId(id) }.getOrNull() ?: return
        if (current.status == DownloadStatus.COMPLETED || current.status == DownloadStatus.CANCELED) return
        val failed = current.copy(
            status = DownloadStatus.FAILED,
            errorCode = code,
            errorMessage = message.take(300),
            updatedAt = System.currentTimeMillis(),
        )
        save(failed)
        AppLogger.e("Download", "${current.title} - ${current.artist}: failed ($code) $message")
    }

    private suspend fun save(task: DownloadTaskEntity) {
        _tasks.update { list ->
            val index = list.indexOfFirst { it.id == task.id }
            if (index >= 0) {
                ArrayList(list).apply { this[index] = task }
            } else {
                (list + task).sortedByDescending { it.createdAt }
            }
        }
        runCatching { dao.update(task) }
            .onFailure { AppLogger.w("Download", "save task failed: ${it.message}") }
    }

    private fun partFile(id: String): File {
        val dir = File(appContext.cacheDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$id.part")
    }

    companion object {
        const val MAX_CONCURRENT = 2

        /**
         * Rewrites a cover URL to request the configured resolution. Currently handles
         * Netease's `?param=300y300` convention; other platforms ignore the hint and
         * rely on [coverEdgeForQuality] to downscale locally. "original" leaves the URL
         * untouched so the full-size image is fetched.
         */
        fun coverUrlForQuality(url: String, quality: String): String {
            if (url.isBlank() || quality == "original") return url
            val size = quality.toIntOrNull() ?: return url
            if (size <= 0) return url
            // Netease: ?param=300y300 -> ?param={size}y{size}
            val rewritten = Regex("""param=\d+y\d+""").replace(url, "param=${size}y$size")
            if (rewritten != url) return rewritten
            // Generic: replace a trailing /300 or /300x300 path segment.
            return Regex("""/(\d+)(x\1)?(?=\.(jpg|jpeg|png|webp))""").replace(url) { m ->
                "/$size${m.groupValues[2]}"
            }
        }

        /** Max edge in px for local downscaling; 0 means keep the original size. */
        fun coverEdgeForQuality(quality: String): Int = when (quality) {
            "original" -> 0
            "500" -> 500
            "800" -> 800
            "1200" -> 1200
            else -> 800
        }
    }
}

/** Fetches a cover image and compresses it to a 300 px JPEG for embedding / saving. */
class CoverFetcher(
    private val maxEdge: Int = 300,
) {
    /** [edgeOverride] lets a download request pick its own cover resolution. */
    suspend fun fetch(url: String, edgeOverride: Int? = null): ByteArray? = withContext(Dispatchers.IO) {
        val edge = edgeOverride ?: maxEdge
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", HttpFileDownloader.DEFAULT_USER_AGENT)
            try {
                if (connection.responseCode !in 200..299) return@withContext null
                val bytes = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    var tooLarge = false
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_COVER_BYTES) {
                            tooLarge = true
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                    if (tooLarge) null else output.toByteArray()
                } ?: return@withContext null
                // When a concrete edge is requested, decode with a power-of-two sample first
                // so a 4000px cover is not fully decoded just to be shrunk to `edge`. Sampling
                // to ~2x the target keeps the final `scale` output visually identical, while
                // bounding peak bitmap memory. Edge<=0 means "original": never sample.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = decodeSampleSize(bounds.outWidth, bounds.outHeight, edge)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                    inSampleSize = sample
                }) ?: return@withContext null
                val scaled = scale(bitmap, edge)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
                out.toByteArray()
            } finally {
                connection.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** Sample so the decoded long edge stays around 2x [edge]; 0 edge (original) means no sampling. */
    internal fun decodeSampleSize(width: Int, height: Int, edge: Int): Int {
        if (edge <= 0) return 1
        val longest = maxOf(width, height)
        val target = edge * 2
        var sample = 1
        while (longest / (sample * 2) >= target) sample = sample shl 1
        return sample
    }

    private fun scale(source: Bitmap, edge: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return source
        if (edge <= 0 || (width <= edge && height <= edge)) return source
        val ratio = edge.toFloat() / maxOf(width, height)
        val targetWidth = (width * ratio).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    companion object {
        private const val MAX_COVER_BYTES = 6 * 1024 * 1024
    }
}
