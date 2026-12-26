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
import com.mutesee.core.source.util.decodeHtmlEntities
import com.mutesee.core.source.util.encodeUriComponent
import com.mutesee.core.source.util.formatBytes
import com.mutesee.core.source.util.formatDuration
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import com.mutesee.core.source.util.strOrNull

class KgSource(private val transport: HttpTransport) {
    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val url = "https://songsearch.kugou.com/song_search_v2?keyword=" + encodeUriComponent(keyword) +
            "&page=$page&pagesize=30&userid=0&clientver=&platform=WebFilter&filter=2&iscorrection=1" +
            "&privilege_filter=0&area_code=1"
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = url,
                headers = mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"),
            ),
        )
        val data = resp.data.asObject()
        val errorCode = data.num("error_code") ?: -1.0
        if (Math.round(errorCode) != 0L) {
            val msg = data.str("error_msg").ifEmpty { data.str("error_code") }
            throw SourceException("酷狗搜索失败: $msg", code = "KG_SEARCH_FAILED", raw = resp.data, url = url)
        }
        val lists = data.obj("data").arr("lists") ?: emptyList()
        val items = lists.mapNotNull { el ->
            val raw = el.asObject() ?: return@mapNotNull null
            val hash = raw.str("FileHash").uppercase()
            if (hash.isEmpty()) return@mapNotNull null
            val durationSeconds = raw.num("Duration") ?: 0.0
            SongItem(
                source = "kg",
                rid = hash,
                name = decodeHtmlEntities(raw.str("SongName")),
                artist = artistNames(raw.arr("Singers")),
                album = decodeHtmlEntities(raw.str("AlbumName")),
                pic = pickCover(raw),
                duration = formatDuration(durationSeconds),
                durationSeconds = durationSeconds,
                quality = parseQuality(raw),
                extra = buildJsonObject {
                    val hq = raw.strOrNull("HQFileHash")?.takeIf { it.isNotEmpty() }
                    if (hq != null) put("hqHash", JsonPrimitive(hq))
                    val sq = raw.strOrNull("SQFileHash")?.takeIf { it.isNotEmpty() }
                    if (sq != null) put("sqHash", JsonPrimitive(sq))
                    raw["Audioid"]?.takeIf { it.primitiveContent()?.isNotEmpty() == true }?.let { put("audioId", it) }
                },
            )
        }
        val dataObj = data.obj("data")
        return SearchResult(
            source = "kg",
            page = page,
            total = dataObj.num("total")?.toLong()?.takeIf { it != 0L },
            count = items.size,
            items = items,
            method = "kg-public-search",
        )
    }

    private fun artistNames(singers: List<JsonElement>?) : String {
        return singers.orEmpty().mapNotNull { el ->
            val s = el.asObject()
            (s.str("name").ifEmpty { s.str("singerName") }).takeIf { it.isNotEmpty() }
        }.joinToString(" / ")
    }

    private fun pickCover(raw: JsonObject): String {
        val keys = listOf(
            "Img", "img", "Image", "image", "AlbumImg", "AlbumPic", "ImgUrl", "imgurl",
            "Pic", "pic", "album_image", "img_url",
        )
        for (k in keys) {
            val v = raw.str(k)
            if (v.isNotEmpty()) {
                if (v.contains("{size}")) return v.replace("{size}", "240")
                if (v.startsWith("http")) return v
            }
        }
        return ""
    }

    private fun parseQuality(raw: JsonObject): List<QualityOption> {
        val list = mutableListOf<QualityOption>()
        fun add(sizeKey: String, level: String, quality: String) {
            val size = raw.num(sizeKey) ?: 0.0
            if (size > 0) list += QualityOption(level = level, quality = quality, size = formatBytes(size))
        }
        add("FileSize", "standard", "普通音质MP3")
        add("HQFileSize", "exhigh", "高音质MP3")
        add("SQFileSize", "lossless", "无损音质FLAC")
        add("ResFileSize", "jymaster", "超清母带FLAC")
        if (list.isEmpty()) list += QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小")
        return list
    }
}
