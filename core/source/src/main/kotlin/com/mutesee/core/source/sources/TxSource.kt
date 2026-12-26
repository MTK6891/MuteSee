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
import com.mutesee.core.source.util.formatBytes
import com.mutesee.core.source.util.formatDuration
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.str
import com.mutesee.core.source.util.stripHtml
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.random.Random
import com.mutesee.core.source.util.long
import com.mutesee.core.source.util.strOrNull

class TxSource(
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val proxyBaseUrlProvider: () -> String = { "" },
) {
    constructor(
        transport: HttpTransport,
        clock: () -> Long = System::currentTimeMillis,
        proxyBaseUrl: String,
    ) : this(transport, clock, proxyBaseUrlProvider = { proxyBaseUrl })

    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val searchid = clock().toString() + randomId(6).uppercase()
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", JsonPrimitive("19"))
                put("cv", JsonPrimitive("2151"))
                put("uin", JsonPrimitive("0"))
                put("_channelid", JsonPrimitive("0"))
                put("_os_version", JsonPrimitive("6.2.9200-2"))
                put("patch", JsonPrimitive("118"))
                put("tmeAppID", JsonPrimitive("qqmusic"))
                put("tmeLoginType", JsonPrimitive(0))
                put("guid", JsonPrimitive("1F70E520B2EAA7D25E11760783C53CA9"))
            })
            put("req_0", buildJsonObject {
                put("module", JsonPrimitive("music.search.SearchCgiService"))
                put("method", JsonPrimitive("DoSearchForQQMusicDesktop"))
                put("param", buildJsonObject {
                    put("grp", JsonPrimitive(1))
                    put("num_per_page", JsonPrimitive(30))
                    put("page_num", JsonPrimitive(page))
                    put("query", JsonPrimitive(keyword))
                    put("search_type", JsonPrimitive(0))
                    put("remoteplace", JsonPrimitive("txt.newclient.top"))
                    put("searchid", JsonPrimitive(searchid))
                })
            })
        }.toString()
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                method = "POST",
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
                    "Referer" to "https://y.qq.com/",
                    "Origin" to "https://y.qq.com",
                    "Accept" to "*/*",
                    "Content-Type" to "application/json",
                ),
                body = payload,
                timeoutMs = 15_000,
            ),
        )
        val data = resp.data.asObject()
        val topCode = data.num("code")?.toInt() ?: -1
        val req0 = data.obj("req_0")
        val req0Code = req0.num("code")?.toInt() ?: -1
        if (topCode != 0 || req0Code != 0) {
            return searchViaProxy(keyword, page, "code=$topCode/$req0Code")
        }
        val reqData = req0.obj("data")
        val body = reqData.obj("body") ?: JsonObject(emptyMap())
        val songSection = body.obj("song")
        val songs = songSection.arr("list") ?: body.arr("item_song") ?: emptyList()
        val items = songs.mapNotNull { el ->
            val song = el.asObject() ?: return@mapNotNull null
            val mid = song.str("mid")
            if (mid.isEmpty()) return@mapNotNull null
            val seconds = song.num("interval") ?: 0.0
            SongItem(
                source = "tx",
                rid = mid,
                name = stripHtml(song.str("name").ifEmpty { song.str("title") }),
                artist = artistNames(song.arr("singer")),
                album = song.obj("album").str("name"),
                pic = qqCover(song.obj("album")),
                duration = formatDuration(seconds),
                durationSeconds = seconds,
                quality = parseQuality(song),
            )
        }
        val total = songSection.long("totalnum")?.takeIf { it != 0L }
            ?: reqData.obj("meta").long("sum")?.takeIf { it != 0L }
        return SearchResult(
            source = "tx",
            page = page,
            total = total,
            count = items.size,
            items = items,
            method = "tx-musicu-desktop",
        )
    }

    private suspend fun searchViaProxy(keyword: String, page: Int, reason: String): SearchResult {
        val proxyBaseUrl = proxyBaseUrlProvider()
        if (proxyBaseUrl.isBlank()) {
            throw SourceException("QQ 搜索失败: $reason; 当前构建未配置备用搜索代理，请在 SourceConfig 中填写 TX_PROXY_BASE_URL", code = "TX_SEARCH_FAILED")
        }
        val url = "${proxyBaseUrl.trimEnd('/')}/search/qq-search.php?name=${encodeUriComponent(keyword)}" +
            "&page=$page&limit=30"
        val resp = fetchJson(
            transport,
            HttpRequest(url = url, headers = mapOf("Accept" to "application/json"), timeoutMs = 15_000),
        )
        val data = resp.data.asObject()
        if (data.num("code")?.toInt() != 200) {
            val detail = data.str("msg").ifEmpty { data.str("code") }
            throw SourceException("QQ 搜索失败: $reason; proxy: $detail", code = "TX_SEARCH_FAILED", raw = resp.data, url = url)
        }
        val list = data.arr("data") ?: emptyList()
        val items = list.mapNotNull { el ->
            val x = el.asObject() ?: return@mapNotNull null
            val rid = x.str("mid").ifEmpty { x.str("id") }
            if (rid.isEmpty()) return@mapNotNull null
            val interval = x.num("interval")
            val duration = x.str("duration").ifEmpty { if (interval != null) formatDuration(interval) else "" }
            SongItem(
                source = "tx",
                rid = rid,
                name = stripHtml(x.str("name").ifEmpty { x.str("title") }),
                artist = x.str("artist"),
                album = x.str("album"),
                pic = x.str("pic"),
                duration = duration,
                durationSeconds = interval,
                quality = parseProxyQuality(x["quality"]),
            )
        }
        return SearchResult(
            source = "tx",
            page = page,
            count = items.size,
            items = items,
            method = "tx-author-proxy-search",
        )
    }

    private fun parseProxyQuality(value: JsonElement?): List<QualityOption> {
        val arr = value?.let { it as? kotlinx.serialization.json.JsonArray } ?: return listOf(
            QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小"),
        )
        if (arr.isEmpty()) return listOf(QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小"))
        return arr.mapNotNull { el ->
            val o = el.asObject() ?: return@mapNotNull null
            QualityOption(
                level = o.str("level").ifEmpty { "standard" },
                quality = o.str("quality").ifEmpty { "普通音质MP3" },
                size = o.strOrNull("size"),
            )
        }.ifEmpty { listOf(QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小")) }
    }

    private fun randomId(len: Int): String {
        val chars = "0123456789abcdefghijklmnopqrstuvwxyz"
        return (1..len).map { chars[Random.nextInt(chars.length)] }.joinToString("")
    }

    private fun artistNames(singers: List<JsonElement>?): String = singers.orEmpty().mapNotNull { el ->
        el.asObject().str("name").takeIf { it.isNotEmpty() }
    }.joinToString(" / ")

    private fun qqCover(album: JsonObject?): String {
        val mid = album.str("mid")
        return if (mid.isEmpty()) "" else "https://y.gtimg.cn/music/photo_new/T002R300x300M000$mid.jpg"
    }

    private fun parseQuality(song: JsonObject): List<QualityOption> {
        val sizes = song.obj("file")?.get("size") as? kotlinx.serialization.json.JsonArray ?: return defaultQuality()
        val map = mapOf(
            "128" to ("standard" to "普通音质MP3"),
            "320" to ("exhigh" to "高音质MP3"),
            "flac" to ("lossless" to "无损音质FLAC"),
            "hires" to ("hires" to "Hi-Res无损音质"),
            "master" to ("jymaster" to "超清母带FLAC"),
            "atmos" to ("atmos" to "全景声"),
        )
        val list = sizes.mapNotNull { el ->
            val f = el.asObject() ?: return@mapNotNull null
            val key = f.str("type")
            val hit = map[key] ?: return@mapNotNull null
            val size = f.num("size") ?: 0.0
            if (size > 0) QualityOption(level = hit.first, quality = hit.second, size = formatBytes(size)) else null
        }
        return list.ifEmpty { defaultQuality() }
    }

    private fun defaultQuality() = listOf(QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小"))
}
