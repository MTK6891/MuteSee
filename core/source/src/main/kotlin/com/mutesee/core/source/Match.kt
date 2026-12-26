package com.mutesee.core.source

import com.mutesee.core.source.util.ChineseText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import java.util.Locale

/** One candidate song with its match score. */
@Serializable
data class MatchCandidate(
    val song: SongItem,
    val score: Double,
)

enum class MatchStatus { Matched, NeedsConfirm, Unmatched }

/** Ranked candidates for one recognized track. */
@Serializable
data class MatchResult(
    val candidates: List<MatchCandidate> = emptyList(),
    val status: MatchStatus = MatchStatus.Unmatched,
) {
    val best: MatchCandidate? get() = candidates.firstOrNull()
}

/** Result of a match run plus the platforms that could not be reached. */
data class MatchOutcome(
    val result: MatchResult,
    val errors: Map<String, String> = emptyMap(),
)

/** Pure scoring rules from DESIGN §6.4 (portable, unit-tested). */
object MatchScorer {
    const val MIN_SCORE = 0.45
    const val CONFIRM_SCORE = 0.6
    const val MAX_CANDIDATES = 6

    /** Tie-break order when two candidates score the same. */
    val PLATFORM_PRIORITY = listOf("kw", "tx", "wy", "kg", "qs", "mg", "bili")

    private val VARIANT_WORDS = listOf("伴奏", "纯音乐", "live", "dj", "remix", "现场", "翻唱")

    /** Splits a credit line into individual performers ("林俊杰 / JJ陆", "A feat. B"). */
    private val ARTIST_SPLIT = Regex(
        "[、/,，&·]|\\s+(?:feat\\.?|ft\\.?|with|x|×)\\s+",
        RegexOption.IGNORE_CASE,
    )

    private const val ARTIST_GUARD = 0.22
    private const val TITLE_GUARD = 0.28
    private const val GUARDED_SCORE = 0.55

    /** Lowercase, full-width folded to half-width, whitespace and punctuation removed. */
    fun normalize(text: String): String {
        if (text.isEmpty()) return ""
        val folded = buildString(text.length) {
            for (raw in text) {
                val c = when {
                    raw == '\u3000' -> ' '
                    raw in '\uFF01'..'\uFF5E' -> (raw.code - 0xFEE0).toChar()
                    else -> raw
                }
                val mapped = ChineseText.fold(c)
                if (mapped.isLetterOrDigit()) append(mapped)
            }
        }
        return folded.lowercase(Locale.ROOT)
    }

    /** Character-bigram Dice coefficient of the normalized strings. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.length < 2 || y.length < 2) return 0.0
        val bigramsX = bigrams(x)
        val bigramsY = bigrams(y)
        val counts = HashMap<String, Int>()
        for (g in bigramsX) counts[g] = (counts[g] ?: 0) + 1
        var overlap = 0
        for (g in bigramsY) {
            val left = counts[g] ?: 0
            if (left > 0) {
                overlap++
                counts[g] = left - 1
            }
        }
        return 2.0 * overlap / (bigramsX.size + bigramsY.size)
    }

    private fun bigrams(s: String): List<String> =
        if (s.length < 2) listOf(s) else List(s.length - 1) { s.substring(it, it + 2) }

    /** Best match of [queryArtist] against the full credit line or any single performer. */
    fun artistSimilarity(queryArtist: String, songArtist: String): Double {
        val full = similarity(queryArtist, songArtist)
        if (songArtist.isBlank()) return 0.0
        val parts = songArtist.split(ARTIST_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        val bestPart = parts.maxOfOrNull { similarity(queryArtist, it) } ?: 0.0
        return maxOf(full, bestPart)
    }

    /** Score of one candidate against the query title and artist. */
    fun score(queryTitle: String, queryArtist: String, song: SongItem): Double {
        val titleSim = similarity(queryTitle, song.name)
        val artistSim = if (queryArtist.isBlank()) 0.0 else artistSimilarity(queryArtist, song.artist)
        val base = if (queryArtist.isBlank()) {
            0.9 * titleSim
        } else {
            0.65 * titleSim + 0.35 * artistSim
        }
        val candidateText = ChineseText.simplify(song.name + " " + song.artist).lowercase(Locale.ROOT)
        val queryText = ChineseText.simplify(queryTitle + " " + queryArtist).lowercase(Locale.ROOT)
        var score = base
        val candidateVariant = VARIANT_WORDS.any { it in candidateText }
        val queryVariant = VARIANT_WORDS.any { it in queryText }
        if (candidateVariant && !queryVariant) score -= 0.15
        val candidateLive = "live" in candidateText || "现场" in candidateText
        val queryLive = "live" in queryText || "现场" in queryText
        if (queryLive && !candidateLive) score -= 0.10
        val qa = normalize(queryArtist)
        if (qa.isNotEmpty() && (qa == normalize(song.artist) || qa == normalize(song.artist.split(ARTIST_SPLIT).firstOrNull().orEmpty()))) {
            score += 0.05
        }
        // A candidate whose title or artist clearly contradicts what we recognized must not be
        // auto-selected; it stays visible as "needs confirm" so the user can pick it.
        if (queryTitle.isNotBlank() && titleSim < TITLE_GUARD) score = minOf(score, GUARDED_SCORE)
        if (queryArtist.isNotBlank() && artistSim < ARTIST_GUARD) score = minOf(score, GUARDED_SCORE)
        return score.coerceIn(0.0, 1.0)
    }

    /**
     * Scores [songs], drops anything under [MIN_SCORE], sorts by score then platform priority
     * and keeps at most [MAX_CANDIDATES].
     */
    fun rank(songs: List<SongItem>, queryTitle: String, queryArtist: String): MatchResult {
        if (queryTitle.isBlank() && queryArtist.isBlank()) {
            return MatchResult(emptyList(), MatchStatus.Unmatched)
        }
        val scored = songs.map { MatchCandidate(it, score(queryTitle, queryArtist, it)) }
            .filter { it.score >= MIN_SCORE }
            .sortedWith(
                compareByDescending<MatchCandidate> { it.score }
                    .thenBy { platformRank(it.song.source) }
                    .thenBy { normalize(it.song.name) }
                    .thenBy { normalize(it.song.artist) }
                    .thenBy { it.song.rid },
            )
            .take(MAX_CANDIDATES)
        val top = scored.firstOrNull()
        val status = when {
            top == null -> MatchStatus.Unmatched
            top.score >= CONFIRM_SCORE -> MatchStatus.Matched
            else -> MatchStatus.NeedsConfirm
        }
        return MatchResult(scored, status)
    }

    private fun platformRank(source: String): Int =
        PLATFORM_PRIORITY.indexOf(source).let { if (it < 0) PLATFORM_PRIORITY.size else it }
}

/**
 * Matches a recognized title/artist against the platforms. Searches kw/tx/wy concurrently
 * (global concurrency capped at [MAX_CONCURRENT_SEARCHES]), caches outcomes for
 * [DEFAULT_CACHE_TTL_MS] in a small LRU and ranks every platform's results together.
 */
class MatchService(
    private val search: suspend (source: String, keyword: String) -> SearchResult,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sources: List<String> = DEFAULT_SOURCES,
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    /** Extra platforms searched in addition to [sources]; defaults to enabled custom sources. */
    private val extraSources: () -> List<String> = { emptyList() },
) {
    constructor(
        engine: SourceEngine,
        clock: () -> Long = System::currentTimeMillis,
    ) : this(
        search = { source, keyword -> engine.search(source, keyword) },
        clock = clock,
        extraSources = { com.mutesee.core.source.custom.CustomSourceRegistry.ids() },
    )

    private data class Entry(val outcome: MatchOutcome, val expiresAt: Long)

    private val cache = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val permits = Semaphore(MAX_CONCURRENT_SEARCHES)

    suspend fun match(title: String, artist: String): MatchOutcome {
        if (title.isBlank() && artist.isBlank()) return MatchOutcome(MatchResult())
        val key = MatchScorer.normalize(title) + "|" + MatchScorer.normalize(artist)
        synchronized(cache) {
            cache[key]?.let { entry ->
                if (entry.expiresAt > clock()) return entry.outcome
                cache.remove(key)
            }
        }
        val keyword = queryKeyword(title, artist)
        if (keyword.isEmpty()) return MatchOutcome(MatchResult())
        val errors = mutableMapOf<String, String>()
        val activeSources = (sources + extraSources()).distinct()
        var songs = searchAll(keyword, errors, activeSources)
        var result = MatchScorer.rank(songs, title, artist)
        // OCR noise or a wrong artist often defeats the combined query. Retry with just the
        // title, then just the artist, before accepting a weak result.
        val allFailed = songs.isEmpty() && errors.size >= activeSources.size
        if (!allFailed && title.isNotBlank() && (result.best?.score ?: 0.0) < MatchScorer.CONFIRM_SCORE) {
            val titleKeyword = ChineseText.simplify(title.trim())
            if (titleKeyword.isNotEmpty() && titleKeyword != keyword) {
                val extra = searchAll(titleKeyword, errors, activeSources)
                if (extra.isNotEmpty()) {
                    songs = (songs + extra).distinctBy { it.source to it.rid }
                    result = MatchScorer.rank(songs, title, artist)
                }
            }
            if (artist.isNotBlank() && (result.best?.score ?: 0.0) < MatchScorer.CONFIRM_SCORE) {
                val artistKeyword = ChineseText.simplify(artist.trim())
                if (artistKeyword.isNotEmpty()) {
                    val extra = searchAll(artistKeyword, errors, activeSources)
                    if (extra.isNotEmpty()) {
                        songs = (songs + extra).distinctBy { it.source to it.rid }
                        result = MatchScorer.rank(songs, title, artist)
                    }
                }
            }
        }
        val outcome = MatchOutcome(result, errors.toMap())
        synchronized(cache) { cache[key] = Entry(outcome, clock() + cacheTtlMs) }
        return outcome
    }

    private suspend fun searchAll(
        keyword: String,
        errors: MutableMap<String, String>,
        activeSources: List<String>,
    ): List<SongItem> =
        coroutineScope {
            activeSources.map { source ->
                async {
                    permits.withPermit {
                        try {
                            search(source, keyword).items
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: SourceException) {
                            synchronized(errors) { errors[source] = e.code ?: "ERROR" }
                            emptyList()
                        } catch (_: Exception) {
                            synchronized(errors) { errors[source] = "ERROR" }
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }

    /** Direct platform search used by the manual-search panel. */
    suspend fun searchPlatform(source: String, keyword: String): SearchResult =
        search(source, keyword.trim())

    fun clearCache() {
        synchronized(cache) { cache.clear() }
    }

    companion object {
        /** Query keyword sent to the platforms: title then artist, folded to Simplified Chinese. */
        fun queryKeyword(title: String, artist: String): String =
            listOf(ChineseText.simplify(title.trim()), ChineseText.simplify(artist.trim()))
                .filter { it.isNotEmpty() }
                .joinToString(" ")

        val DEFAULT_SOURCES: List<String> = listOf("kw", "tx", "wy")
        const val DEFAULT_CACHE_TTL_MS = 10 * 60 * 1000L
        const val MAX_CONCURRENT_SEARCHES = 2
        const val MAX_CACHE_ENTRIES = 128
    }
}
