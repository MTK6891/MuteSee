package com.mutesee.core.source.config

import com.mutesee.core.source.custom.CustomSourceRegistry
import kotlinx.serialization.Serializable

@Serializable
data class SourceInfo(
    val id: String,
    val name: String,
    val levels: List<String>,
    val gateway: Boolean,
    val levelLabels: Map<String, String> = emptyMap(),
)

object SourceConfig {
    const val GATEWAY_APP_ID = "qingmusic-android"

    /**
     * Signing secret for the third-party music gateway. The real value is not published:
     * fill it in locally before building, and never commit it.
     */
    const val GATEWAY_SIGN_SECRET = ""
    const val GATEWAY_APP_VERSION = "1.4.2"
    const val GATEWAY_VERSION_CODE = "26"
    const val GATEWAY_PACKAGE = "com.qingmusic.changqing"
    const val GATEWAY_RESOLVE_PATH = "/music/resolve-url"

    /** Gateway mirrors; add your own mirror URLs locally. Empty disables gateway resolution. */
    val GATEWAY_BASE_URLS: List<String> = emptyList()

    /** Backup search proxy for QQ Music; leave empty to disable the proxy fallback. */
    const val TX_PROXY_BASE_URL = ""

    /** Search proxy for Qishui Music; leave empty to disable this source. */
    const val QS_PROXY_BASE_URL = ""

    val LEVEL_LABELS = mapOf(
        "standard" to "标准音质",
        "exhigh" to "超高音质",
        "lossless" to "无损音质",
        "hires" to "Hi-Res 无损",
        "atmos" to "全景声",
        "atmos_plus" to "沉浸臻品 2.0",
        "master" to "超清母带",
        "sky" to "沉浸全景声",
        "jyeffect" to "高清臻音",
        "jymaster" to "超清母带",
        "sur" to "臻品全景声",
        "clear" to "蝰蛇超清",
        "bili192" to "B站高品质",
    )

    private val definitions = listOf(
        Triple("kw", "酷我音乐", listOf("standard", "exhigh", "lossless", "atmos", "atmos_plus", "master")),
        Triple("kg", "酷狗音乐", listOf("standard", "exhigh", "lossless", "hires", "atmos", "clear")),
        Triple("wy", "网易云音乐", listOf("standard", "exhigh", "lossless", "hires", "sky", "jyeffect", "jymaster")),
        Triple("tx", "QQ音乐", listOf("standard", "exhigh", "lossless", "sur", "jymaster")),
        Triple("qs", "汽水音乐", listOf("standard", "exhigh", "lossless", "hires", "atmos")),
        Triple("bili", "哔哩哔哩", listOf("bili192")),
        Triple("mg", "咪咕音乐", listOf("standard")),
    )

    val SOURCES: List<SourceInfo> = definitions.map { (id, name, levels) ->
        SourceInfo(
            id = id,
            name = name,
            levels = levels,
            gateway = id != "bili",
            levelLabels = levels.associateWith { LEVEL_LABELS[it] ?: it },
        )
    }

    val SOURCE_IDS: List<String> = SOURCES.map { it.id }

    /** Built-in sources followed by every enabled custom source, in load order. */
    fun allSourceIds(): List<String> = SOURCE_IDS + CustomSourceRegistry.ids()

    /** Platforms searched by default (built-in plus enabled custom sources). */
    fun activeSourceIds(): List<String> = allSourceIds()

    /** Built-in and enabled custom sources. */
    fun allSources(): List<SourceInfo> = SOURCES + CustomSourceRegistry.infos()

    fun source(id: String): SourceInfo? =
        SOURCES.firstOrNull { it.id == id } ?: CustomSourceRegistry.info(id)
}
