package com.mutesee.feature.search

import com.mutesee.core.source.LevelPolicy
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.mutesee.core.source.SourceSearchOutcome

/** Pseudo-platform id that shows every platform's results in one list. */
const val ALL_PLATFORMS = "all"

/** How one platform's search is doing. */
enum class PlatformLoadState { Pending, Ready, Failed }

/** Snapshot of one platform tab. */
data class PlatformSummary(
    val id: String,
    val count: Int?,
    val state: PlatformLoadState,
)

/**
 * Builds the platform tab list in the fixed platform order. A platform without an outcome is
 * still loading while a search is running; after the search ends it counts as failed.
 */
fun platformSummaries(
    outcomes: Map<String, SourceSearchOutcome>,
    searching: Boolean,
): List<PlatformSummary> = SourceConfig.allSourceIds().map { id ->
    val outcome = outcomes[id]
    val result = outcome?.result
    when {
        result != null -> PlatformSummary(id, result.items.size, PlatformLoadState.Ready)
        outcome != null -> PlatformSummary(id, null, PlatformLoadState.Failed)
        searching -> PlatformSummary(id, null, PlatformLoadState.Pending)
        else -> PlatformSummary(id, null, PlatformLoadState.Failed)
    }
}

/** Number of songs gathered across all platforms so far. */
fun totalSongCount(summaries: List<PlatformSummary>): Int =
    summaries.sumOf { it.count ?: 0 }

/** All results in platform order, each song keeping its own source. */
fun allSongs(outcomes: Map<String, SourceSearchOutcome>): List<SongItem> =
    SourceConfig.allSourceIds().flatMap { outcomes[it]?.result?.items ?: emptyList() }

/** Songs of a single platform. */
fun platformSongs(outcomes: Map<String, SourceSearchOutcome>, source: String): List<SongItem> =
    outcomes[source]?.result?.items ?: emptyList()

// A slower provider may insert its batch above songs already on screen. Their lazy
// item keys must survive this insertion, including duplicate IDs returned by a provider.
internal fun searchRowKeys(songs: List<SongItem>): List<String> {
    val occurrences = HashMap<String, Int>(songs.size)
    return songs.map { song ->
        val key = "${song.source.length}:${song.source}:${song.rid}"
        val ordinal = occurrences[key] ?: 0
        occurrences[key] = ordinal + 1
        "$ordinal:$key"
    }
}

/** The best quality level this particular song lists, or null when the platform gave none. */
fun songHighestLevel(song: SongItem): String? {
    val platformLevels = SourceConfig.source(song.source)?.levels ?: emptyList()
    return platformLevels.lastOrNull { level -> song.quality.any { it.level == level } }
        ?: song.quality.lastOrNull()?.level?.takeIf { it.isNotBlank() }
}


/** Quality levels offered in the search-tab picker for [platform], highest first. */
fun searchQualityOptions(platform: String): List<String> =
    if (platform == ALL_PLATFORMS) {
        SourceConfig.allSourceIds()
            .flatMap { SourceConfig.source(it)?.levels.orEmpty() }
            .distinct()
            .sortedByDescending { LevelPolicy.tier(it) }
    } else {
        LevelPolicy.levelsHighToLow(platform)
    }

/**
 * The picker selection that still applies when a single platform is shown: a level the
 * platform does not list falls back to the automatic (highest available) choice.
 */
fun effectiveSearchQuality(platform: String, selected: String): String? =
    selected.takeIf {
        it.isNotBlank() && (platform == ALL_PLATFORMS || LevelPolicy.supports(platform, it))
    }

/** Quality used for a single-song download or pre-check from the search tab. */
fun searchDownloadLevel(song: SongItem, selectedQuality: String?): String =
    selectedQuality
        ?.takeIf { it.isNotBlank() }
        ?.let { LevelPolicy.closestLevel(song.source, it) }
        ?: songHighestLevel(song)
        ?: LevelPolicy.DEFAULT_LEVEL
