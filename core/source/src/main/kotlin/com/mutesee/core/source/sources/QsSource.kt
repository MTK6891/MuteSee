package com.mutesee.core.source.sources

import com.mutesee.core.source.QualityOption
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.fetchJson
import com.mutesee.core.source.util.arr
import com.mutesee.core.source.util.asObject
import com.mutesee.core.source.util.encodeUriComponent
import com.mutesee.core.source.util.formatDuration
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.str
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import com.mutesee.core.source.util.strOrNull

class QsSource(
    private val transport: HttpTransport,
    private val proxyBaseUrlProvider: () -> String = { "" },
) {
    constructor(
        transport: HttpTransport,
        proxyBaseUrl: String,
    ) : this(transport, proxyBaseUrlProvider = { proxyBaseUrl })

    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val proxyBaseUrl = proxyBaseUrlProvider()
        if (proxyBaseUrl.isBlank()) {
            throw SourceException("当前构建未配置汽水搜索代理，请在 SourceConfig 中填写 QS_PROXY_BASE_URL", code = "QS_PROXY_NOT_CONFIGURED")
        }
        val url = "${proxyBaseUrl.trimEnd('/')}/search/qishui-search.php?keyword=${encodeUriComponent(keyword)}" +
            "&page=$page&limit=30"
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = url,
                headers = mapOf("Accept" to "application/json", "User-Agent" to "okhttp/4.12.0"),
                timeoutMs = 15_000,
            ),
        )
        val data = resp.data.asObject()
        val errno = data.num("errno")
        if (errno != null && errno != 0.0) {
            throw SourceException(
                "汽水搜索失败: " + data.str("msg").ifEmpty { data.str("errno") },
                code = "QS_SEARCH_FAILED",
                raw = resp.data,
                url = url,
            )
        }
        val list = data.obj("data").arr("list") ?: emptyList()
        val items = list.mapNotNull { el ->
            val it = el.asObject() ?: return@mapNotNull null
            val rid = it.str("item_id")
            if (rid.isEmpty()) return@mapNotNull null
            val durationSeconds = it.num("duration") ?: 0.0
            val extra = buildJsonObject {
                it.strOrNull("play_url")?.takeIf { v -> v.isNotEmpty() }?.let { put("playUrl", JsonPrimitive(it)) }
                it.strOrNull("video_id")?.takeIf { v -> v.isNotEmpty() }?.let { put("videoId", JsonPrimitive(it)) }
            }
            SongItem(
                source = "qs",
                rid = rid,
                name = it.str("title"),
                artist = it.obj("author_info").str("name"),
                album = it.str("collection_name"),
                pic = it.str("cover_url"),
                duration = formatDuration(durationSeconds),
                durationSeconds = durationSeconds,
                quality = listOf(
                    QualityOption(level = "standard", quality = "标准音质", size = "未知大小"),
                    QualityOption(level = "lossless", quality = "无损音质", size = "未知大小"),
                ),
                extra = extra.takeIf { e -> e.isNotEmpty() },
            )
        }
        return SearchResult(
            source = "qs",
            page = page,
            count = items.size,
            items = items,
            method = "qs-author-proxy-search",
        )
    }
}
