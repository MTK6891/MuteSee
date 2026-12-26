package com.mutesee.core.source

import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.config.GatewayConfigHolder
import com.mutesee.core.source.config.SourceInfo
import com.mutesee.core.source.custom.CustomSourceClient
import com.mutesee.core.source.custom.CustomSourceRegistry
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.JvmHttpTransport
import com.mutesee.core.source.sources.BiliSource
import com.mutesee.core.source.sources.KgSource
import com.mutesee.core.source.sources.KwSource
import com.mutesee.core.source.sources.MgSource
import com.mutesee.core.source.sources.QsSource
import com.mutesee.core.source.sources.TxSource
import com.mutesee.core.source.sources.WySource
import com.mutesee.core.source.util.has
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.str
import com.mutesee.core.source.util.strOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import com.mutesee.core.source.util.arr

/**
 * Unified music source engine: search + playable URL resolution across 7 platforms.
 * Search fan-out is limited to [MAX_CONCURRENT_SEARCHES] at a time and results are cached
 * in memory for 10 minutes.
 */
class SourceEngine(
    private val transport: HttpTransport = JvmHttpTransport(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val gatewayBaseUrls: List<String>? = null,
    private val ticket: String? = null,
    private val gatewaySignSecret: String? = null,
    private val txProxyBaseUrl: String? = null,
    private val qsProxyBaseUrl: String? = null,
    private val mgSignSalt: String? = null,
) {
    private val gateway = GatewayClient(
        transport = transport,
        baseUrls = gatewayBaseUrls,
        clock = clock,
        ticket = ticket,
        signSecret = gatewaySignSecret,
        configProvider = { GatewayConfigHolder.get() },
    )
    private val kw = KwSource(transport)
    private val kg = KgSource(transport)
    private val wy = WySource(transport)
    private val tx = TxSource(
        transport = transport,
        clock = clock,
        proxyBaseUrlProvider = { txProxyBaseUrl ?: GatewayConfigHolder.get().txProxyBaseUrl },
    )
    private val qs = QsSource(
        transport = transport,
        proxyBaseUrlProvider = { qsProxyBaseUrl ?: GatewayConfigHolder.get().qsProxyBaseUrl },
    )
    private val mg = MgSource(
        transport = transport,
        clock = clock,
        signSaltProvider = { mgSignSalt ?: GatewayConfigHolder.get().mgSignSalt },
        deviceIdProvider = { GatewayConfigHolder.get().mgDeviceId.ifBlank { MgSource.MG_DEVICE_ID } },
    )
    private val bili = BiliSource(transport, clock)
    private val customClient = CustomSourceClient(transport)

    private val searchPermits = Semaphore(MAX_CONCURRENT_SEARCHES)
    private val lyricsSource = LyricsSource(transport, clock)
    private val trackMetaSource = TrackMetaSource(transport)

    /** Lyrics for [song], or null when none could be found.
     *  When [verbatim] is true, word-level timings are returned for sources that
     *  support them (Kugou KRC, Netease YRC); others fall back to line-synced LRC. */
    suspend fun fetchLyrics(song: SongItem, verbatim: Boolean = false): Lyrics? =
        lyricsSource.fetch(song, verbatim)

    /** Best-effort extra audio-tag metadata (date, track/disc number, composer, etc.). */
    suspend fun fetchTrackMeta(song: SongItem): TrackMeta = trackMetaSource.fetch(song)

    private data class CacheEntry<T>(val value: T, val expiresAt: Long)

    private val searchCache = HashMap<String, CacheEntry<SearchResult>>()
    private val resolveCache = HashMap<String, CacheEntry<ResolveResult>>()

    fun listSources(): List<SourceInfo> = SourceConfig.allSources()

    suspend fun search(source: String, keyword: String, page: Int = 1): SearchResult {
        assertSource(source)
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            throw SourceException("keyword is required", code = "INVALID_KEYWORD")
        }
        val safePage = Math.max(1, page)
        val key = "search|$source|$trimmed|$safePage"
        synchronized(searchCache) {
            searchCache[key]?.let { entry ->
                if (entry.expiresAt > clock()) return entry.value
                searchCache.remove(key)
            }
        }
        val result = when (source) {
            "kw" -> kw.search(trimmed, safePage)
            "kg" -> kg.search(trimmed, safePage)
            "wy" -> wy.search(trimmed, safePage)
            "tx" -> tx.search(trimmed, safePage)
            "qs" -> qs.search(trimmed, safePage)
            "mg" -> mg.search(trimmed, safePage)
            "bili" -> bili.search(trimmed, safePage)
            else -> CustomSourceRegistry.get(source)?.let { config ->
                customClient.search(config, trimmed, safePage)
            } ?: throw SourceException("Unknown source: $source", code = "INVALID_SOURCE")
        }.copy(levels = SourceConfig.source(source)?.levels ?: emptyList())
        synchronized(searchCache) {
            searchCache[key] = CacheEntry(result, clock() + cacheTtlMs)
        }
        return result
    }

    suspend fun resolve(source: String, rid: String, level: String = "standard"): ResolveResult {
        assertSource(source)
        if (rid.isBlank()) {
            throw SourceException("rid is required", code = "INVALID_RID")
        }
        val meta = SourceConfig.source(source)!!
        val chosenLevel = level.ifBlank { "standard" }
        if (chosenLevel !in meta.levels) {
            throw SourceException(
                "Unsupported level \"$chosenLevel\" for $source. Supported: ${meta.levels.joinToString(", ")}",
                code = "INVALID_LEVEL",
            )
        }
        val key = "resolve|$source|$rid|$chosenLevel"
        synchronized(resolveCache) {
            resolveCache[key]?.let { entry ->
                if (entry.expiresAt > clock()) return entry.value
                resolveCache.remove(key)
            }
        }
        val custom = CustomSourceRegistry.get(source)
        val resolved = if (source == "bili") {
            bili.resolve(rid, chosenLevel)
        } else if (custom != null) {
            customClient.resolve(custom, rid, chosenLevel)
        } else {
            val payload = gateway.resolve(source, rid, chosenLevel)
            val data = payload.data
            val url = data.str("url")
            val format = data.str("format").ifEmpty {
                if (url.lowercase().contains(".flac")) "flac" else ""
            }
            val headers = data.obj("headers")?.let { h ->
                h.mapNotNull { (k, v) ->
                    v.primitiveContent()?.let { k to it }
                }.toMap()
            }
            val backup = (data.arr("backupUrls") ?: data.arr("backup_urls"))
                ?.mapNotNull { it.primitiveContent()?.takeIf { s -> s.isNotEmpty() } }
                ?: emptyList()
            ResolveResult(
                source = source,
                rid = rid,
                level = chosenLevel,
                url = url,
                backupUrls = backup,
                headers = headers,
                expiresAt = data["expiresAt"]?.primitiveContent()
                    ?: data["expires_at"]?.primitiveContent(),
                duration = data.num("duration")?.toLong(),
                format = format.ifEmpty { null },
                playbackMode = data.str("playback_mode").ifEmpty { "direct" },
                needDecrypt = data.str("need_decrypt") == "true" || data.str("need_decrypt") == "1",
                encryption = data["encryption"]?.takeIf { it !is JsonNull },
                cenc = data["cenc"]?.takeIf { it !is JsonNull }
                    ?: data["cek"]?.takeIf { it !is JsonNull },
                traceId = payload.traceId,
                raw = data,
            )
        }
        synchronized(resolveCache) {
            resolveCache[key] = CacheEntry(resolved, clock() + cacheTtlMs)
        }
        return resolved
    }

    /** Searches every platform with global concurrency capped at 2; failures stay per-platform. */
    suspend fun searchAll(
        keyword: String,
        page: Int = 1,
        sources: List<String> = SourceConfig.allSourceIds(),
        onProgress: ((SourceSearchOutcome) -> Unit)? = null,
    ): List<SourceSearchOutcome> {
        if (keyword.trim().isEmpty()) {
            throw SourceException("keyword is required", code = "INVALID_KEYWORD")
        }
        for (s in sources) assertSource(s)
        return coroutineScope {
            sources.map { source ->
                async {
                    searchPermits.withPermit {
                        val outcome = try {
                            SourceSearchOutcome(source = source, result = search(source, keyword, page))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: SourceException) {
                            SourceSearchOutcome(source = source, error = e)
                        } catch (e: Exception) {
                            SourceSearchOutcome(
                                source = source,
                                error = SourceException(e.message ?: "Unknown error", code = "UNKNOWN", cause = e),
                            )
                        }
                        onProgress?.invoke(outcome)
                        outcome
                    }
                }
            }.awaitAll()
        }
    }

    /** Drops one cached resolve result, e.g. after the download link returned 403. */
    fun evictResolve(source: String, rid: String, level: String) {
        synchronized(resolveCache) { resolveCache.remove("resolve|$source|$rid|$level") }
    }

    fun clearCache() {
        synchronized(searchCache) { searchCache.clear() }
        synchronized(resolveCache) { resolveCache.clear() }
    }

    private fun assertSource(source: String) {
        if (SourceConfig.source(source) == null) {
            throw SourceException(
                "Unknown source: $source. Available: ${SourceConfig.allSourceIds().joinToString(", ")}",
                code = "INVALID_SOURCE",
            )
        }
    }

    companion object {
        const val DEFAULT_CACHE_TTL_MS = 10 * 60 * 1000L
        const val MAX_CONCURRENT_SEARCHES = 2
    }
}
