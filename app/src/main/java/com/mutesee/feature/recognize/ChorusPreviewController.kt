package com.mutesee.feature.recognize

import android.content.Context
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.mutesee.data.recognize.TrackEntity
import com.mutesee.core.source.ChorusLocator
import com.mutesee.core.source.Lyrics
import com.mutesee.core.source.ResolveResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the 30-second chorus preview is doing for the active track. */
sealed interface PreviewStatus {
    data object Idle : PreviewStatus
    data object Preparing : PreviewStatus
    data object Buffering : PreviewStatus
    data object Playing : PreviewStatus
    data object Error : PreviewStatus
}

/**
 * Plays a short chorus excerpt for a recognized song without touching the main player queue.
 * The start position comes from repeated lyric lines when available, otherwise roughly a
 * third of the track. Stops itself after 30 seconds, on track change, or on release.
 */
@OptIn(UnstableApi::class)
@Stable
class ChorusPreviewController(
    context: Context,
    private val engine: SourceEngine,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    var activeTrackId by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf<PreviewStatus>(PreviewStatus.Idle)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(ChorusLocator.PREVIEW_LENGTH_MS)
        private set
    var startMs by mutableLongStateOf(0L)
        private set
    var levelLabel by mutableStateOf<String?>(null)
        private set

    /** Incremented whenever a preview fails, so the screen can show a snackbar once. */
    var errorVersion by mutableIntStateOf(0)
        private set

    private var token = 0
    private var playJob: Job? = null
    private var tickerJob: Job? = null
    private var startApplied = false
    private var pendingStartMs = 0L
    private var pendingTotalMs = 0L
    private var pendingLyrics: Lyrics? = null
    private var fallbackLevel: String? = null
    private var resolvingLevel: String? = null
    private var activeSongForFallback: SongItem? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (activeTrackId == null || status is PreviewStatus.Idle) return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (status !is PreviewStatus.Preparing) status = PreviewStatus.Buffering
                }
                Player.STATE_READY -> {
                    if (!startApplied) {
                        startApplied = true
                        val total = player.duration
                        if (total != C.TIME_UNSET && total > 0L) pendingTotalMs = total
                        val start = if (pendingTotalMs > 0L) {
                            ChorusLocator.startMs(pendingLyrics, pendingTotalMs)
                        } else {
                            pendingStartMs
                        }
                        startMs = start
                        runCatching { player.seekTo(start) }
                        player.volume = 0f
                        player.playWhenReady = true
                        status = PreviewStatus.Playing
                        startTicker()
                    } else if (status !is PreviewStatus.Preparing) {
                        status = if (player.playWhenReady) PreviewStatus.Playing else PreviewStatus.Buffering
                    }
                }
                Player.STATE_ENDED -> finish()
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (activeTrackId == null) return
            val next = fallbackLevel
            if (next != null && next != resolvingLevel) {
                fallbackLevel = null
                resolveAndPlay(next)
                return
            }
            status = PreviewStatus.Error
            stopTicker()
            errorVersion++
        }
    }

    init {
        player.addListener(listener)
    }

    fun toggle(track: TrackEntity) {
        if (activeTrackId == track.id && (status is PreviewStatus.Preparing || status is PreviewStatus.Buffering || status is PreviewStatus.Playing)) {
            stop()
            return
        }
        val source = track.source ?: return
        val rid = track.rid ?: return
        stopInternal()
        val myToken = ++token
        activeTrackId = track.id
        status = PreviewStatus.Preparing
        positionMs = 0L
        durationMs = ChorusLocator.PREVIEW_LENGTH_MS
        startMs = 0L
        startApplied = false
        playJob = scope.launch {
            val durationSec = durationFromCandidates(track)
            val song = SongItem(
                source = source,
                rid = rid,
                name = track.title,
                artist = track.artist,
                durationSeconds = durationSec,
            )
            activeSongForFallback = song
            val lyricsJob = async {
                runCatching {
                    withTimeoutOrNull(LYRICS_TIMEOUT_MS) { engine.fetchLyrics(song) }
                }.getOrNull()
            }
            val chosen = track.level?.takeIf { it.isNotBlank() } ?: LevelPolicyFallback.default
            val levels = listOfNotNull(
                chosen,
                "standard".takeIf { it != chosen },
                "exhigh".takeIf { it != chosen },
            )
            var resolved: ResolveResult? = null
            var lastFailure: Throwable? = null
            for (level in levels) {
                if (myToken != token) return@launch
                try {
                    // A hanging gateway request must not keep the row spinning for a minute;
                    // give up on this quality quickly and try the next fallback.
                    val attempt = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                        engine.resolve(source, rid, level)
                    }
                    if (attempt == null) {
                        lastFailure = IllegalStateException("timeout")
                        continue
                    }
                    if (attempt.needDecrypt) {
                        lastFailure = IllegalStateException("encrypted")
                        continue
                    }
                    if (attempt.url.isBlank()) continue
                    resolved = attempt
                    resolvingLevel = level
                    levelLabel = level
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastFailure = e
                }
            }
            val lyrics = lyricsJob.await()
            if (myToken != token) return@launch
            if (resolved == null) {
                status = PreviewStatus.Error
                errorVersion++
                return@launch
            }
            val metaTotal = durationSec?.times(1000)?.toLong()?.takeIf { it > 0L } ?: 0L
            val resolvedTotal = resolved.duration?.times(1000L)?.takeIf { it > 0L } ?: 0L
            pendingTotalMs = metaTotal.takeIf { it > 0L } ?: resolvedTotal
            pendingLyrics = lyrics
            pendingStartMs = ChorusLocator.startMs(lyrics, pendingTotalMs)
            startMs = pendingStartMs
            val supported = com.mutesee.core.source.LevelPolicy.levelsFor(source)
            val preferredFallback = supported.lastOrNull { it == "standard" } ?: supported.firstOrNull()
            fallbackLevel = preferredFallback?.takeIf { it != resolvingLevel }
            startPlayback(resolved)
        }
    }

    fun stop() {
        stopInternal()
    }

    fun release() {
        stopInternal()
        token++
        scope.cancel()
        player.removeListener(listener)
        runCatching { player.release() }
    }

    private fun stopInternal() {
        token++
        playJob?.cancel()
        playJob = null
        stopTicker()
        runCatching {
            player.stop()
            player.clearMediaItems()
        }
        activeTrackId = null
        status = PreviewStatus.Idle
        positionMs = 0L
        startApplied = false
        resolvingLevel = null
        fallbackLevel = null
        activeSongForFallback = null
    }

    private fun resolveAndPlay(level: String) {
        val song = activeSongForFallback ?: return
        playJob?.cancel()
        playJob = scope.launch {
            status = PreviewStatus.Preparing
            startApplied = false
            try {
                val resolved = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    engine.resolve(song.source, song.rid, level)
                }
                if (resolved == null || resolved.needDecrypt || resolved.url.isBlank()) {
                    status = PreviewStatus.Error
                    errorVersion++
                    return@launch
                }
                resolvingLevel = level
                levelLabel = level
                fallbackLevel = null
                val lyrics = pendingLyrics
                if (pendingTotalMs <= 0L) {
                    pendingTotalMs = resolved.duration?.times(1000L) ?: 0L
                }
                pendingStartMs = ChorusLocator.startMs(lyrics, pendingTotalMs)
                startPlayback(resolved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = PreviewStatus.Error
                errorVersion++
            }
        }
    }

    private fun startPlayback(resolved: ResolveResult) {
        val song = activeSongForFallback ?: return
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
        val mediaItem = MediaItem.Builder()
            .setUri(resolved.url)
            .setMediaId("${song.source}:${song.rid}")
            .build()
        val mediaSource = ProgressiveMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
        status = PreviewStatus.Buffering
        player.stop()
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val elapsed = (player.currentPosition - startMs).coerceAtLeast(0L)
                positionMs = elapsed.coerceAtMost(ChorusLocator.PREVIEW_LENGTH_MS)
                val fadeIn = (elapsed / 300f).coerceIn(0f, 1f)
                val remaining = ChorusLocator.PREVIEW_LENGTH_MS - elapsed
                val fadeOut = (remaining / 700f).coerceIn(0f, 1f)
                runCatching { player.volume = minOf(fadeIn, fadeOut).coerceIn(0f, 1f) }
                if (elapsed >= ChorusLocator.PREVIEW_LENGTH_MS) {
                    finish()
                    return@launch
                }
                delay(100)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun finish() {
        stopInternal()
    }

    private fun durationFromCandidates(track: TrackEntity): Double? {
        val candidates = CandidateCodec.decode(track.candidatesJson)
        val match = candidates.firstOrNull {
            it.song.source == track.source && it.song.rid == track.rid
        } ?: candidates.firstOrNull()
        return match?.song?.durationSeconds?.takeIf { it > 0.0 }
    }

    private object LevelPolicyFallback {
        const val default = "lossless"
    }

    private companion object {
        const val LYRICS_TIMEOUT_MS = 2_500L
        const val RESOLVE_TIMEOUT_MS = 6_000L
        const val UserAgent =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
