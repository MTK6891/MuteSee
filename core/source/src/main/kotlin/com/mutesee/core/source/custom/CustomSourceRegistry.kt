package com.mutesee.core.source.custom

import com.mutesee.core.source.config.SourceInfo

/**
 * Process-wide registry of enabled custom sources. The app reloads it from its database
 * whenever a source is imported, toggled or deleted; the engine and config look it up so a
 * custom source behaves like any built-in platform (search, match, pre-check, download).
 */
object CustomSourceRegistry {
    @Volatile
    private var configs: Map<String, CustomSourceConfig> = emptyMap()

    /** Replaces the active set; disabled configs are dropped and never used at runtime. */
    fun setActive(list: List<CustomSourceConfig>) {
        val map = LinkedHashMap<String, CustomSourceConfig>()
        for (config in list) {
            if (config.enabled) map[config.id] = config
        }
        configs = map
    }

    fun clear() = setActive(emptyList())

    /** Ids of enabled custom sources, in load order. */
    fun ids(): List<String> = configs.keys.toList()

    fun get(id: String): CustomSourceConfig? = configs[id]

    fun infos(): List<SourceInfo> = configs.values.map { it.toInfo() }

    fun info(id: String): SourceInfo? = configs[id]?.toInfo()

    /** Display name of [level] as declared by an active custom source, if any. */
    fun levelName(level: String): String? =
        configs.values.asSequence()
            .flatMap { it.levels.asSequence() }
            .firstOrNull { it.id == level && it.name.isNotBlank() }
            ?.name

    fun CustomSourceConfig.toInfo(): SourceInfo = SourceInfo(
        id = id,
        name = name,
        levels = levelIds(),
        gateway = false,
        levelLabels = levelLabels(),
    )
}
