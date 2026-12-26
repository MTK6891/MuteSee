package com.mutesee.feature.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.mutesee.core.source.ResolveResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the player is doing right now. */
sealed interface PlaybackStatus {
    data object Idle : PlaybackStatus
    data class Resolving(val level: String) : PlaybackStatus
    data object Buffering : PlaybackStatus
    data object Playing : PlaybackStatus
    data object Paused : PlaybackStatus
    data class Error(val reason: PlaybackErrorReason, val level: String) : PlaybackStatus
}

/**
 * Owns the single ExoPlayer instance for the whole app. Tapping a song queues the visible
 * list and resolves it at lossless quality, stepping down automatically when a level is
 * missing or encrypted; the player screen can switch to any level directly. Audio is cached
 * on disk (see [AudioCache]) and playback is exposed to the system through [PlaybackService].
 */
@Stable
class PlayerController(
    context: Context,
    private val engine: SourceEngine,
    private val audioCache: AudioCache,
    private val onSongStarted: (SongItem) -> Unit = {},
    /** Default quality from settings; used whenever no explicit quality was chosen. */
    private val defaultQuality: () -> String? = { null },
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @OptIn(UnstableApi::class)
    internal val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    var current by mutableStateOf<SongItem?>(null)
        private set
    var level by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf<PlaybackStatus>(PlaybackStatus.Idle)
        private set
    var expanded by mutableStateOf(false)
        private set

    /** When true the queue loops back to its first song after the last one ends. */
    var repeatAll by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var lyricsState by mutableStateOf<LyricsState>(LyricsState.Idle)
        private set

    /** Songs of the list the current song was started from (previous/next walk this list). */
    var queue by mutableStateOf<List<SongItem>>(emptyList())
        private set
    var queueIndex by mutableIntStateOf(-1)
        private set

    val hasPrevious: Boolean get() = queueIndex > 0
    val hasNext: Boolean get() = queueIndex >= 0 && queueIndex + 1 < queue.size

    private var playJob: Job? = null
    private var lyricsJob: Job? = null
    private var progressJob: Job? = null
    private var token = 0
    private var pendingLevels: List<String> = emptyList()
    private var activeIndex = -1
    private var autoMode = false
    /** Preferred quality chosen for this session; null follows the default-quality setting. */
    private var playQuality: String? = null

    private fun effectiveQuality(): String? =
        playQuality?.takeIf { it.isNotBlank() } ?: defaultQuality()?.takeIf { it.isNotBlank() }
    private var lastReason = PlaybackErrorReason.Unknown

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (current == null) return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (status !is PlaybackStatus.Resolving) status = PlaybackStatus.Buffering
                }
                Player.STATE_READY -> {
                    val d = player.duration
                    if (d != C.TIME_UNSET && d > 0) durationMs = d
                    if (status !is PlaybackStatus.Resolving) {
                        status = if (player.playWhenReady) PlaybackStatus.Playing else PlaybackStatus.Paused
                    }
                }
                Player.STATE_ENDED -> {
                    positionMs = durationMs
                    when {
                        hasNext -> skipNext()
                        repeatAll && queue.isNotEmpty() && queueIndex >= 0 -> {
                            queueIndex = 0
                            startSong(queue[0])
                        }
                        else -> status = PlaybackStatus.Paused
                    }
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            progressJob?.cancel()
            progressJob = null
            if (isPlaying) {
                progressJob = scope.launch {
                    while (isActive && player.isPlaying) {
                        syncProgress()
                        delay(300)
                    }
                }
            } else if (player.playbackState == Player.STATE_READY) {
                syncProgress()
            }
            if (current != null && player.playbackState == Player.STATE_READY &&
                status !is PlaybackStatus.Resolving
            ) {
                status = if (isPlaying) PlaybackStatus.Playing else PlaybackStatus.Paused
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // System media controls can seek even while playback is paused.
            if (reason == Player.DISCONTINUITY_REASON_SEEK) syncProgress()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback failed: ${error.errorCodeName} ${error.message}")
            val index = activeIndex
            if (autoMode && index >= 0 && index + 1 < pendingLevels.size) {
                resolveAndPlay(index + 1)
            } else {
                status = PlaybackStatus.Error(PlaybackErrorReason.Unknown, level.orEmpty())
            }
        }
    }

    init {
        player.addListener(listener)
    }

    private fun syncProgress() {
        if (current == null || status is PlaybackStatus.Resolving) return
        positionMs = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        if (d != C.TIME_UNSET && d > 0) durationMs = d
    }

    /**
     * Starts [songs] at [startIndex]. The list becomes the playback queue so the player
     * and the system controls can skip to the previous or next song.
     */
    fun playQueue(songs: List<SongItem>, startIndex: Int) = playQueue(songs, startIndex, playQuality)

    /** Starts the queue at [startIndex], preferring [quality] (null = default quality setting). */
    fun playQueue(songs: List<SongItem>, startIndex: Int, quality: String?) {
        if (songs.isEmpty()) return
        val previousQuality = effectiveQuality()
        playQuality = quality?.takeIf { it.isNotBlank() }
        val chosenQuality = effectiveQuality()
        val index = startIndex.coerceIn(songs.indices)
        val song = songs[index]
        val sameSong = song.isSameSongAs(current)
        queue = songs
        queueIndex = index
        if (sameSong) {
            expanded = true
            if (chosenQuality != previousQuality) {
                // A new quality choice applies to the song that is already loaded.
                startSong(song)
                return
            }
            // An explicit request to play again counts as another play (e.g. tapped in History).
            onSongStarted(song)
            if (lyricsState is LyricsState.Idle) loadLyrics(song)
            when (status) {
                is PlaybackStatus.Error -> retry()
                is PlaybackStatus.Paused -> player.play()
                else -> Unit
            }
            return
        }
        // Tapping a song in a list opens the full player; skipping tracks keeps the current
        // collapsed or expanded state.
        expanded = true
        startSong(song)
    }

    /** Jumps to the next song of the queue, if any. */
    fun skipNext() {
        if (!hasNext) return
        val next = queueIndex + 1
        queueIndex = next
        startSong(queue[next])
    }

    /** Jumps to the previous song of the queue, or restarts the current one at the front. */
    fun skipPrevious() {
        if (hasPrevious) {
            val prev = queueIndex - 1
            queueIndex = prev
            startSong(queue[prev])
        } else if (current != null && (player.currentPosition > 3_000L || status is PlaybackStatus.Paused)) {
            seekTo(0L)
            if (status is PlaybackStatus.Paused) player.play()
        }
    }

    /** Plays [newLevel] of the current song without automatic downgrade. */
    fun selectLevel(newLevel: String) {
        val song = current ?: return
        if (newLevel !in selectableLevels(song.source)) return
        if (newLevel == level && status !is PlaybackStatus.Error) return
        // Pause instead of stop(): stop() drops the player to IDLE, which makes the media
        // service tear down its notification and stop itself while the new link resolves.
        player.pause()
        positionMs = 0L
        startResolve(listOf(newLevel), allowFallback = false)
    }

    /** Retries loading lyrics for the current song (after a miss). */
    fun reloadLyrics() {
        val song = current ?: return
        loadLyrics(song)
    }

    fun retry() {
        val song = current ?: return
        val target = level?.takeIf { it in selectableLevels(song.source) }
        startResolve(target?.let { listOf(it) } ?: defaultPlayLevels(song.source), allowFallback = target == null)
    }

    fun togglePlayPause() {
        if (current == null) return
        when (status) {
            is PlaybackStatus.Resolving -> Unit
            is PlaybackStatus.Error -> retry()
            else -> when {
                player.playbackState == Player.STATE_ENDED -> {
                    player.seekTo(0L)
                    positionMs = 0L
                    player.play()
                }
                player.playWhenReady -> player.pause()
                else -> player.play()
            }
        }
    }

    fun seekTo(ms: Long) {
        val safe = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.seekTo(safe)
        positionMs = safe
    }

    /** Toggles looping the whole queue once the last song finishes. */
    fun toggleRepeatAll() {
        repeatAll = !repeatAll
    }

    fun expand() {
        if (current != null) expanded = true
    }

    fun collapse() {
        expanded = false
    }

    fun release() {
        token++
        scope.cancel()
        player.removeListener(listener)
        player.release()
    }

    private fun startSong(song: SongItem) {
        playJob?.cancel()
        token++
        // Only pause: the next MediaItem replaces the paused one in startPlayback(). Stopping
        // the player here would drop it to IDLE between songs, which removes the system media
        // notification and lets the media service shut itself down (notification gone for good).
        player.pause()
        current = song
        level = null
        positionMs = 0L
        durationMs = song.durationSeconds?.times(1000)?.toLong()?.takeIf { it > 0 } ?: 0L
        lastReason = PlaybackErrorReason.Unknown
        onSongStarted(song)
        loadLyrics(song)
        startResolve(playLevelsFor(song.source, effectiveQuality()), allowFallback = true)
    }

    private fun loadLyrics(song: SongItem) {
        lyricsJob?.cancel()
        lyricsState = LyricsState.Loading
        lyricsJob = scope.launch {
            val found = try {
                engine.fetchLyrics(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (current?.isSameSongAs(song) == true) {
                lyricsState = if (found != null && found.lines.isNotEmpty()) {
                    LyricsState.Ready(found)
                } else {
                    LyricsState.Missing
                }
            }
        }
    }

    private fun startResolve(candidates: List<String>, allowFallback: Boolean) {
        pendingLevels = candidates
        autoMode = allowFallback
        lastReason = PlaybackErrorReason.Unknown
        if (allowFallback) activeIndex = 0
        resolveAndPlay(0)
    }

    private fun resolveAndPlay(index: Int) {
        val song = current ?: return
        if (index >= pendingLevels.size) {
            status = PlaybackStatus.Error(lastReason, level.orEmpty())
            return
        }
        playJob?.cancel()
        val myToken = ++token
        activeIndex = index
        val candidate = pendingLevels[index]
        level = candidate
        status = PlaybackStatus.Resolving(candidate)
        playJob = scope.launch {
            var reason: PlaybackErrorReason? = null
            try {
                val resolved = engine.resolve(song.source, song.rid, candidate)
                if (myToken != token) return@launch
                when {
                    resolved.needDecrypt -> reason = PlaybackErrorReason.Decrypt
                    resolved.url.isBlank() -> reason = PlaybackErrorReason.Unavailable
                    else -> {
                        startPlayback(resolved, candidate)
                        return@launch
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (myToken != token) return@launch
                reason = playbackErrorReason(e)
            }
            if (myToken == token) {
                lastReason = reason
                if (autoMode && index + 1 < pendingLevels.size) {
                    resolveAndPlay(index + 1)
                } else {
                    status = PlaybackStatus.Error(lastReason, candidate)
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun startPlayback(resolved: ResolveResult, chosenLevel: String) {
        val song = current ?: return
        val requestHeaders = buildMap {
            put("User-Agent", UserAgent)
            resolved.headers?.forEach { (k, v) -> put(k, v) }
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(UserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(requestHeaders)
        // The resolved link can carry a fresh signature every time, so the cache key is
        // based on the song and level instead of the URL.
        val cacheKey = "${song.source}:${song.rid}:$chosenLevel"
        val dataSourceFactory = CacheDataSource.Factory()
            .setCache(audioCache.cache())
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .setCacheKeyFactory { cacheKey }
        val metadata = MediaMetadata.Builder()
            .setTitle(song.name)
            .setArtist(song.artist.ifBlank { null })
            .setAlbumTitle(song.album.ifBlank { null })
            .apply { if (song.pic.isNotBlank()) setArtworkUri(Uri.parse(song.pic)) }
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(resolved.url)
            .setMediaId("${song.source}:${song.rid}")
            .setMediaMetadata(metadata)
            .build()
        val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        PlaybackService.start(appContext)
        status = PlaybackStatus.Buffering
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
        level = chosenLevel
    }

    private companion object {
        const val TAG = "MuteSeePlayer"
        const val UserAgent =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
