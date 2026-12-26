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
import kotlinx.serialization.json.JsonObject

class KwSource(private val transport: HttpTransport) {
    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val pn = Math.max(0, page) - 1
        val url = "http://search.kuwo.cn/r.s?client=kt&all=" + encodeUriComponent(keyword) +
            "&pn=$pn&rn=30&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1" +
            "&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1"
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = url,
                headers = mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"),
            ),
        )
        val data = resp.data.asObject()
        val list = data.arr("abslist") ?: emptyList()
        val items = list.mapNotNull { element ->
            val song = element.asObject() ?: return@mapNotNull null
            val rid = song.str("MUSICRID").replace("MUSIC_", "")
            val nMinfo = song.str("N_MINFO")
            if (rid.isEmpty() || nMinfo.isEmpty()) return@mapNotNull null
            val durationSeconds = song.num("DURATION") ?: 0.0
            SongItem(
                source = "kw",
                rid = rid,
                name = song.str("SONGNAME").ifEmpty { song.str("NAME") },
                artist = song.str("ARTIST").replace("&", "、"),
                album = song.str("ALBUM"),
                pic = cover(song),
                duration = formatDuration(durationSeconds),
                durationSeconds = durationSeconds,
                quality = parseQuality(nMinfo),
            )
        }
        return SearchResult(
            source = "kw",
            page = page,
            total = data.num("TOTAL")?.toLong()?.takeIf { it != 0L },
            count = items.size,
            items = items,
            method = "kw-public-search",
        )
    }

    private fun cover(song: JsonObject): String {
        val albumPic = song.str("web_albumpic_short")
        if (albumPic.isNotEmpty()) {
            return "https://img4.kuwo.cn/star/albumcover/" + albumPic.replaceFirst("120", "800")
        }
        val artistPic = song.str("web_artistpic_short")
        if (artistPic.isNotEmpty()) {
            return "https://img1.kuwo.cn/star/starheads/" + artistPic.replaceFirst("120", "800")
        }
        return ""
    }

    private fun parseQuality(nMinfo: String): List<QualityOption> {
        val result = mutableListOf<QualityOption>()
        val regex = Regex("level:(\\w+),bitrate:(\\d+),format:(\\w+),size:([\\w.]+)")
        for (part in nMinfo.split(";")) {
            val m = regex.find(part) ?: continue
            val bitrate = m.groupValues[2]
            val level = levelByBitrate[bitrate] ?: "standard"
            result += QualityOption(
                level = level,
                quality = qualityLabel[level] ?: "普通音质MP3",
                size = formatBytes((m.groupValues[4].toDoubleOrNull() ?: 0.0) * 1024 * 1024) + " (约)",
                rawSize = m.groupValues[4],
                format = m.groupValues[3],
            )
        }
        if (result.isEmpty()) {
            result += QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小")
        }
        return result
    }

    private companion object {
        val levelByBitrate = mapOf(
            "128" to "standard",
            "320" to "exhigh",
            "2000" to "lossless",
            "4000" to "hires",
            "11000" to "dolby",
            "20201" to "atmos",
            "20501" to "atmos_plus",
            "20900" to "jymaster",
        )
        val qualityLabel = mapOf(
            "standard" to "普通音质MP3",
            "exhigh" to "高音质MP3",
            "lossless" to "无损音质FLAC",
            "hires" to "Hi-Res无损音质",
            "dolby" to "杜比全景声",
            "atmos" to "蝰蛇全景声FLAC",
            "atmos_plus" to "沉浸臻品2.0",
            "jymaster" to "超清母带FLAC",
        )
    }
}
