package com.mutesee.core.source.sources

import com.mutesee.core.source.QualityOption
import com.mutesee.core.source.ResolveResult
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
import com.mutesee.core.source.util.md5Hex
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.parseClockDuration
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.str
import com.mutesee.core.source.util.stripHtml
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.net.URLEncoder

class BiliSource(
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Session(
        val buvid3: String,
        val buvid4: String,
        val cookie: String,
        val mixinKey: String,
    )

    @Volatile
    private var session: Session? = null

    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val resp = biliGet(
            "/x/web-interface/search/type",
            mapOf(
                "search_type" to "video",
                "keyword" to keyword,
                "page" to page.toString(),
                "page_size" to "30",
            ),
        )
        val data = resp
        if (data.num("code")?.toInt() != 0) {
            throw SourceException(
                "B 站搜索失败: " + data.str("message").ifEmpty { data.str("code") },
                code = "BILI_SEARCH_FAILED",
                raw = resp,
            )
        }
        val resultObj = data.obj("data")
        val results = resultObj.arr("result") ?: emptyList()
        val items = results.mapNotNull { el ->
            val v = el.asObject() ?: return@mapNotNull null
            val bvid = v.str("bvid")
            if (bvid.isEmpty()) return@mapNotNull null
            val seconds = parseClockDuration(v.str("duration"))
            val picRaw = v.str("pic")
            val pic = if (picRaw.startsWith("//")) "https:$picRaw" else picRaw
            val extra = buildJsonObject {
                v["aid"]?.let { put("aid", it) }
                v["play"]?.let { put("play", it) }
                v["typeid"]?.let { put("types", it) }
            }
            SongItem(
                source = "bili",
                rid = bvid,
                name = stripHtml(v.str("title")),
                artist = v.str("author").ifEmpty { "未知UP主" },
                album = "哔哩哔哩",
                pic = pic,
                duration = formatDuration(seconds.toDouble()),
                durationSeconds = seconds.toDouble(),
                quality = listOf(QualityOption(level = "bili192", quality = "B站高品质", format = "m4a")),
                extra = extra.takeIf { it.isNotEmpty() },
            )
        }
        return SearchResult(
            source = "bili",
            page = page,
            total = resultObj.num("numResults")?.toLong()?.takeIf { it != 0L },
            count = items.size,
            items = items,
            method = "bili-wbi-search",
        )
    }

    suspend fun resolve(rid: String, level: String = "bili192"): ResolveResult {
        val current = getSession()
        val viewResp = biliGet("/x/web-interface/view", mapOf("bvid" to rid))
        val view = viewResp
        val viewData = view.obj("data")
        if (view.num("code")?.toInt() != 0 || viewData == null) {
            throw SourceException(
                "无法获取哔哩哔哩视频详情: " + view.str("message").ifEmpty { view.str("code") },
                code = "BILI_RESOLVE_FAILED",
                raw = viewResp,
            )
        }
        val pages = viewData.arr("pages") ?: emptyList()
        val cid = pages.firstOrNull()?.asObject()?.str("cid")?.takeIf { it.isNotEmpty() }
            ?: viewData.str("cid")
        if (cid.isEmpty()) {
            throw SourceException("无法获取哔哩哔哩分 P 标识", code = "BILI_RESOLVE_FAILED")
        }
        val playResp = biliGet(
            "/x/player/playurl",
            mapOf(
                "bvid" to rid,
                "cid" to cid,
                "fnval" to "4048",
                "fourk" to "1",
                "qn" to "127",
            ),
        )
        val play = playResp
        val pd = play.obj("data")
        if (play.num("code")?.toInt() != 0 || pd == null) {
            throw SourceException(
                "无法获取哔哩哔哩播放地址: " + play.str("message").ifEmpty { play.str("code") },
                code = "BILI_RESOLVE_FAILED",
                raw = playResp,
            )
        }
        val audios = pd.obj("dash").arr("audio") ?: emptyList()
        var url = ""
        var backupUrls: List<String> = emptyList()
        var mimeType = "audio/mp4"
        var bandwidth = 0L
        if (audios.isNotEmpty()) {
            val sorted = audios.mapNotNull { it.asObject() }.sortedByDescending { it.num("bandwidth") ?: 0.0 }
            val best = sorted.first()
            url = best.str("baseUrl").ifEmpty { best.str("base_url") }
            backupUrls = (best.arr("backupUrl") ?: best.arr("backup_url"))
                ?.mapNotNull { it.primitiveContent()?.takeIf { s -> s.isNotEmpty() } }.orEmpty()
            mimeType = best.str("mimeType").ifEmpty { "audio/mp4" }
            bandwidth = best.num("bandwidth")?.toLong() ?: 0L
        } else {
            val durl = pd.arr("durl")
            if (durl != null && durl.isNotEmpty()) {
                val first = durl.first().asObject()
                url = first.str("url")
                backupUrls = first.arr("backup_url")
                    ?.mapNotNull { it.primitiveContent()?.takeIf { s -> s.isNotEmpty() } }.orEmpty()
                mimeType = "audio/mp4"
            }
        }
        if (url.isEmpty()) {
            throw SourceException("哔哩哔哩没有返回可用音频地址", code = "BILI_RESOLVE_FAILED", raw = playResp)
        }
        return ResolveResult(
            source = "bili",
            rid = rid,
            level = level,
            url = url,
            backupUrls = backupUrls,
            headers = mapOf(
                "Referer" to "https://www.bilibili.com/video/$rid",
                "User-Agent" to UA,
                "Cookie" to current.cookie,
            ),
            duration = viewData.num("duration")?.toLong() ?: 0L,
            format = "m4a",
            mimeType = mimeType,
            playbackMode = "direct",
            extra = buildJsonObject {
                if (cid.matches(Regex("\\d+"))) put("cid", JsonPrimitive(cid.toLong())) else put("cid", JsonPrimitive(cid))
                viewData["title"]?.let { put("title", it) }
                val owner = viewData.obj("owner").str("name")
                put("owner", JsonPrimitive(owner))
                viewData["pic"]?.let { put("pic", it) }
                put("bandwidth", JsonPrimitive(bandwidth))
            },
        )
    }

    private suspend fun biliGet(path: String, params: Map<String, String>) : JsonObject {
        val s = getSession()
        val url = "https://api.bilibili.com$path?${wbiSign(params, s.mixinKey, clock())}"
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = url,
                headers = mapOf(
                    "User-Agent" to UA,
                    "Referer" to "https://www.bilibili.com/",
                    "Cookie" to s.cookie,
                    "Accept" to "application/json",
                ),
                timeoutMs = 15_000,
            ),
        )
        return resp.data as? JsonObject ?: throw SourceException(
            "B 站返回格式异常", code = "BILI_INVALID_JSON", raw = resp.data, url = url,
        )
    }

    private suspend fun getSession(): Session {
        session?.let { return it }
        val baseHeaders = mapOf("User-Agent" to UA, "Referer" to "https://www.bilibili.com/")
        val spiResp = fetchJson(
            transport,
            HttpRequest(url = "https://api.bilibili.com/x/frontend/finger/spi", headers = baseHeaders, timeoutMs = 15_000),
        )
        val d = spiResp.data.asObject().obj("data")
        val buvid3 = d.str("b_3")
        val buvid4 = d.str("b_4")
        val cookie = listOf(if (buvid3.isNotEmpty()) "buvid3=$buvid3" else "", if (buvid4.isNotEmpty()) "buvid4=$buvid4" else "")
            .filter { it.isNotEmpty() }.joinToString("; ")
        val navResp = fetchJson(
            transport,
            HttpRequest(
                url = "https://api.bilibili.com/x/web-interface/nav",
                headers = baseHeaders + mapOf("Cookie" to cookie),
                timeoutMs = 15_000,
            ),
        )
        val wbi = navResp.data.asObject().obj("data").obj("wbi_img")
        val imgKey = wbi.str("img_url").substringAfterLast('/').substringBefore('.')
        val subKey = wbi.str("sub_url").substringAfterLast('/').substringBefore('.')
        if (imgKey.isEmpty() || subKey.isEmpty()) {
            throw SourceException("无法获取 B 站 WBI 密钥", code = "BILI_WBI_FAILED", raw = navResp.data)
        }
        val raw = imgKey + subKey
        val mixinKey = MIXIN_TAB.map { idx -> raw.getOrNull(idx)?.toString() ?: "" }.joinToString("").take(32)
        val created = Session(buvid3, buvid4, cookie, mixinKey)
        session = created
        return created
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Safari/537.36"

        val MIXIN_TAB = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9, 42, 19, 29, 28,
            14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4, 22, 25, 54, 21,
            56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
        )

        fun mixinKeyFromRaw(raw: String): String =
            MIXIN_TAB.map { idx -> raw.getOrNull(idx)?.toString() ?: "" }.joinToString("").take(32)

        fun wbiSign(params: Map<String, String>, mixinKey: String, nowMs: Long): String {
            val signed = params.toMutableMap()
            signed["wts"] = (nowMs / 1000).toString()
            val query = signed.keys.sorted().joinToString("&") { key ->
                val value = signed.getValue(key).replace(Regex("[!'()*]"), "")
                "${encodeUriComponent(key)}=${encodeUriComponent(value)}"
            }
            val wRid = md5Hex(query + mixinKey)
            return "$query&w_rid=$wRid"
        }
    }
}
