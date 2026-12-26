package com.mutesee.core.source

import com.mutesee.core.source.config.SourceConfig

/**
 * Quality-level rules shared by matching, candidate switching and pre-check.
 *
 * Every platform lists its levels from lowest to highest in [SourceConfig]. Levels with the
 * same meaning on different platforms (e.g. hires / atmos / sur) are grouped into tiers so a
 * requested level can be mapped onto another platform by closeness.
 */
object LevelPolicy {
    const val DEFAULT_LEVEL = "lossless"

    /** Pseudo level for the download-check picker: highest playable level of the song's platform. */
    const val AUTO_LEVEL = "auto"

    /** Levels offered for the batch-quality picker, lowest to highest. */
    val BATCH_LEVELS: List<String> = listOf(
        "standard", "exhigh", "lossless", "hires", "atmos", "atmos_plus", "master",
    )

    private val TIERS: Map<String, Int> = mapOf(
        "standard" to 0,
        "bili192" to 0,
        "exhigh" to 1,
        "lossless" to 2,
        "hires" to 3,
        "jyeffect" to 3,
        "atmos" to 4,
        "sky" to 4,
        "sur" to 4,
        "clear" to 4,
        "master" to 5,
        "jymaster" to 5,
        "atmos_plus" to 5,
    )

    fun tier(level: String): Int = TIERS[level] ?: 2

    /** Every level of [source], lowest to highest. */
    fun levelsFor(source: String?): List<String> =
        source?.let { SourceConfig.source(it)?.levels } ?: emptyList()

    /** Every level of [source], highest first (the order shown in pickers). */
    fun levelsHighToLow(source: String?): List<String> = levelsFor(source).reversed()

    fun supports(source: String?, level: String?): Boolean =
        source != null && level != null && level.isNotBlank() && level in levelsFor(source)

    /**
     * The level of [source] that delivers [requested]'s quality tier: the same name when the
     * platform uses it, otherwise that platform's own name for the same tier (e.g. Master
     * on Kuwo is jymaster on NetEase). Null when the platform has no level at that tier.
     */
    fun levelAtTier(source: String?, requested: String?): String? {
        val levels = levelsFor(source)
        if (levels.isEmpty() || requested.isNullOrBlank()) return null
        if (requested in levels) return requested
        val target = tier(requested)
        return levels.firstOrNull { tier(it) == target }
    }

    /**
     * The level of [source] closest to [requested]. Keeps the requested level when the platform
     * has it; otherwise picks the nearest tier, preferring a lower one on ties.
     */
    fun closestLevel(source: String?, requested: String?): String? {
        val levels = levelsFor(source)
        if (levels.isEmpty()) return null
        if (requested != null && requested in levels) return requested
        val target = tier(requested ?: DEFAULT_LEVEL)
        return levels.minWithOrNull(
            compareBy<String> { kotlin.math.abs(tier(it) - target) }
                .thenBy { tier(it) }
                .thenBy { levels.indexOf(it) },
        )
    }

    /**
     * Downgrade chain for [source], from the requested tier downwards and never above it.
     * For a level the platform lists, the chain starts at that exact level; otherwise it starts
     * at the highest platform level not above the requested tier.
     */
    fun downgradeChain(source: String?, requested: String?): List<String> {
        val levels = levelsFor(source)
        if (levels.isEmpty() || requested.isNullOrBlank()) return emptyList()
        val exact = levels.indexOf(requested)
        if (exact >= 0) return sublistByTier(levels, levels.subList(0, exact + 1))
        val target = tier(requested)
        val anchor = levels.indices
            .filter { tier(levels[it]) <= target }
            .maxWithOrNull(compareBy<Int> { tier(levels[it]) }.thenBy { it })
            ?: return emptyList()
        return sublistByTier(levels, levels.subList(0, anchor + 1))
    }

    /**
     * Highest tier first. Platform lists are not always sorted by tier (NetEase lists Sky
     * before its lower-tier JY effect), so a plain reverse would offer a lower tier first.
     */
    private fun sublistByTier(levels: List<String>, subset: List<String>): List<String> =
        subset.sortedWith(
            compareByDescending<String> { tier(it) }.thenByDescending { levels.indexOf(it) },
        )
}
