package com.mutesee.core.source

import com.mutesee.core.source.config.SourceConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

enum class PrecheckState { Available, Encrypted, NoResource, Other }

data class PrecheckRequest(
    val key: String,
    val source: String,
    val rid: String,
    val level: String,
    val title: String = "",
    val artist: String = "",
)

data class PrecheckOutcome(
    val key: String,
    val source: String,
    val rid: String,
    val levelRequested: String,
    val levelActual: String? = null,
    val state: PrecheckState,
    val degraded: Boolean = false,
    val reasonCode: String? = null,
    val resolved: ResolveResult? = null,
    /** True when the requested tier was found on another platform (exact level kept). */
    val switched: Boolean = false,
    /** True when no source offered the requested tier and a lower level will be used instead. */
    val noSourceForLevel: Boolean = false,
)

/**
 * Checks whether the chosen quality of each song can actually be fetched, using a resolve
 * cache with a 60 minute TTL and at most [MAX_CONCURRENCY] parallel resolves.
 *
 * For an explicitly chosen tier the manager first tries the matched platform, then searches
 * the other enabled platforms for the same song at the same tier. When no platform can
 * serve that tier it falls back to the highest lower level available on any of them and
 * marks the outcome [PrecheckOutcome.noSourceForLevel]. [LevelPolicy.AUTO_LEVEL] simply
 * walks the matched platform's levels from highest to lowest and never reports a downgrade.
 */
class PrecheckManager(
    private val resolve: suspend (source: String, rid: String, level: String) -> ResolveResult,
    private val search: (suspend (source: String, keyword: String) -> SearchResult)? = null,
    private val availableSources: () -> List<String> = { emptyList() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxConcurrency: Int = MAX_CONCURRENCY,
) {
    constructor(
        engine: SourceEngine,
        clock: () -> Long = System::currentTimeMillis,
    ) : this(
        resolve = { source, rid, level -> engine.resolve(source, rid, level) },
        search = { source, keyword -> engine.search(source, keyword) },
        availableSources = { SourceConfig.activeSourceIds() },
        clock = clock,
    )

    private data class Entry(val result: ResolveResult, val expiresAt: Long)

    private data class Candidate(val source: String, val rid: String)

    private val cache = HashMap<String, Entry>()

    private fun cacheKey(source: String, rid: String, level: String) = "$source|$rid|$level"

    /** Cached playable link for this exact source/rid/level, when still inside the TTL. */
    fun cached(source: String, rid: String, level: String): ResolveResult? {
        val now = clock()
        synchronized(cache) {
            val entry = cache[cacheKey(source, rid, level)] ?: return null
            if (entry.expiresAt > now) return entry.result
            cache.remove(cacheKey(source, rid, level))
            return null
        }
    }

    suspend fun precheck(
        requests: List<PrecheckRequest>,
        autoFallback: Boolean = true,
        onProgress: ((done: Int, total: Int, outcome: PrecheckOutcome) -> Unit)? = null,
    ): List<PrecheckOutcome> = coroutineScope {
        val permits = Semaphore(maxConcurrency.coerceAtLeast(1))
        val total = requests.size
        val done = AtomicInteger(0)
        requests.map { request ->
            async {
                val outcome = permits.withPermit { evaluate(request, autoFallback) }
                onProgress?.invoke(done.incrementAndGet(), total, outcome)
                outcome
            }
        }.awaitAll()
    }

    private suspend fun evaluate(request: PrecheckRequest, autoFallback: Boolean): PrecheckOutcome {
        val requested = request.level.ifBlank { LevelPolicy.DEFAULT_LEVEL }
        if (requested == LevelPolicy.AUTO_LEVEL) return autoEvaluate(request)
        val targetTier = LevelPolicy.tier(requested)
        // A platform may name the same tier differently (Master on Kuwo = Master/jymaster on
        // NetEase). Serving that same-tier level keeps the chosen quality, so it is not a switch.
        val ownLevel = LevelPolicy.levelAtTier(request.source, requested)
        val originalExact = if (ownLevel != null) {
            attempt(request, ownLevel, degraded = false)
        } else {
            invalidLevel(request, requested)
        }
        if (originalExact.state == PrecheckState.Available) return originalExact

        // The matched platform can't serve the chosen tier: look for the same song on the
        // other enabled platforms before settling for a lower tier.
        val candidates = findCandidates(request)
        for (candidate in candidates) {
            val level = LevelPolicy.levelAtTier(candidate.source, requested) ?: continue
            val attempt = attempt(
                request.copy(source = candidate.source, rid = candidate.rid),
                level,
                degraded = false,
            )
            if (attempt.state == PrecheckState.Available) {
                return attempt.copy(switched = true)
            }
        }
        if (!autoFallback) return originalExact

        // No platform offers the chosen tier: download the best lower tier we can find,
        // preferring the matched platform and then the other matched candidates.
        val chains = ArrayList<Candidate>()
        chains += Candidate(request.source, request.rid)
        candidates.forEach { if (it != chains.first()) chains += it }
        var firstFailure: PrecheckOutcome? = originalExact
        for (candidate in chains) {
            val chain = LevelPolicy.downgradeChain(candidate.source, requested)
                .filter { LevelPolicy.tier(it) < targetTier }
            for (level in chain) {
                val attempt = attempt(
                    request.copy(source = candidate.source, rid = candidate.rid),
                    level,
                    degraded = true,
                )
                if (attempt.state == PrecheckState.Available) {
                    return attempt.copy(
                        degraded = true,
                        switched = candidate.source != request.source,
                        noSourceForLevel = true,
                    )
                }
                if (firstFailure == null && candidate.source == request.source) firstFailure = attempt
            }
        }
        return firstFailure ?: invalidLevel(request, requested)
    }

    /** Auto: highest playable level of the matched platform, no downgrade notice. */
    private suspend fun autoEvaluate(request: PrecheckRequest): PrecheckOutcome {
        val levels = LevelPolicy.levelsHighToLow(request.source)
        if (levels.isEmpty()) return invalidLevel(request, LevelPolicy.AUTO_LEVEL)
        var firstFailure: PrecheckOutcome? = null
        for (level in levels) {
            val attempt = attempt(request, level, degraded = false)
            if (attempt.state == PrecheckState.Available) return attempt
            if (firstFailure == null) firstFailure = attempt
        }
        return firstFailure ?: invalidLevel(request, LevelPolicy.AUTO_LEVEL)
    }

    private fun invalidLevel(request: PrecheckRequest, requested: String) = PrecheckOutcome(
        key = request.key,
        source = request.source,
        rid = request.rid,
        levelRequested = request.level,
        levelActual = requested.takeIf { it != LevelPolicy.AUTO_LEVEL },
        state = PrecheckState.Other,
        reasonCode = "INVALID_LEVEL",
    )

    /** Searches the other enabled platforms for the same song; best-scoring matches first. */
    private suspend fun findCandidates(request: PrecheckRequest): List<Candidate> {
        val searcher = search ?: return emptyList()
        if (request.title.isBlank()) return emptyList()
        val others = availableSources().filter { it != request.source }
        if (others.isEmpty()) return emptyList()
        val keyword = MatchService.queryKeyword(request.title, request.artist)
        if (keyword.isBlank()) return emptyList()
        val songs = coroutineScope {
            others.map { source ->
                async {
                    try {
                        searcher(source, keyword).items
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }
        if (songs.isEmpty()) return emptyList()
        return MatchScorer.rank(songs, request.title, request.artist)
            .candidates
            .filter { it.score >= MatchScorer.CONFIRM_SCORE }
            .map { Candidate(it.song.source, it.song.rid) }
            .filter { it.source != request.source }
            .distinct()
            .take(MAX_CROSS_SOURCE_CANDIDATES)
    }

    private suspend fun attempt(
        request: PrecheckRequest,
        level: String,
        degraded: Boolean,
    ): PrecheckOutcome {
        if (!LevelPolicy.supports(request.source, level)) {
            return failure(request, level, PrecheckState.Other, "INVALID_LEVEL", degraded)
        }
        cached(request.source, request.rid, level)?.let { result ->
            return PrecheckOutcome(
                key = request.key,
                source = request.source,
                rid = request.rid,
                levelRequested = request.level,
                levelActual = level,
                state = PrecheckState.Available,
                degraded = degraded,
                resolved = result,
            )
        }
        val result = try {
            resolve(request.source, request.rid, level)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceException) {
            val code = e.code ?: "UNKNOWN"
            return when {
                code == "ENCRYPTED" -> failure(request, level, PrecheckState.Encrypted, code, degraded)
                code.contains("NO_RESOURCE") || code.contains("NOT_FOUND") ->
                    failure(request, level, PrecheckState.NoResource, code, degraded)
                else -> failure(request, level, PrecheckState.Other, code, degraded)
            }
        } catch (_: Exception) {
            return failure(request, level, PrecheckState.Other, "UNKNOWN", degraded)
        }
        if (result.needDecrypt || result.playbackMode.equals("local", ignoreCase = true)) {
            return failure(request, level, PrecheckState.Encrypted, "ENCRYPTED", degraded)
        }
        if (result.url.isBlank()) {
            return failure(request, level, PrecheckState.NoResource, "NO_RESOURCE", degraded)
        }
        synchronized(cache) {
            if (cache.size >= MAX_CACHE_ENTRIES) {
                val now = clock()
                val iterator = cache.entries.iterator()
                while (iterator.hasNext()) {
                    if (iterator.next().value.expiresAt <= now) iterator.remove()
                }
                if (cache.size >= MAX_CACHE_ENTRIES) {
                    cache.entries.iterator().next().let { iterator.remove() }
                }
            }
            cache[cacheKey(request.source, request.rid, level)] =
                Entry(result, clock() + ttlMs)
        }
        return PrecheckOutcome(
            key = request.key,
            source = request.source,
            rid = request.rid,
            levelRequested = request.level,
            levelActual = level,
            state = PrecheckState.Available,
            degraded = degraded,
            resolved = result,
        )
    }

    private fun failure(
        request: PrecheckRequest,
        level: String,
        state: PrecheckState,
        reasonCode: String,
        degraded: Boolean = false,
    ) = PrecheckOutcome(
        key = request.key,
        source = request.source,
        rid = request.rid,
        levelRequested = request.level,
        levelActual = level,
        state = state,
        degraded = degraded,
        reasonCode = reasonCode,
    )

    /** Drops one cached link so the next resolve asks the platform again. */
    fun invalidate(source: String, rid: String, level: String) {
        synchronized(cache) { cache.remove(cacheKey(source, rid, level)) }
    }

    fun clearCache() {
        synchronized(cache) { cache.clear() }
    }

    companion object {
        const val DEFAULT_TTL_MS = 60 * 60 * 1000L
        const val MAX_CONCURRENCY = 2
        const val MAX_CACHE_ENTRIES = 256
        const val MAX_CROSS_SOURCE_CANDIDATES = 3
    }
}
