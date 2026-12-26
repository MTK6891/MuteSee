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
import com.mutesee.core.source.util.md5Hex
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

class MgSource(
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val signSaltProvider: () -> String = { MG_SIGN_SALT },
    private val deviceIdProvider: () -> String = { MG_DEVICE_ID },
) {
    constructor(
        transport: HttpTransport,
        clock: () -> Long = System::currentTimeMillis,
        signSalt: String = MG_SIGN_SALT,
    ) : this(transport, clock, signSaltProvider = { signSalt })

    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val signSalt = signSaltProvider()
        if (signSalt.isBlank()) {
            throw SourceException("当前构建未配置咪咕音源，请在 MgSource.kt 中填写 MG_SIGN_SALT 与 MG_DEVICE_ID", code = "MG_NOT_CONFIGURED")
        }
        val time = clock().toString()
        val switchJson = """{"song":1,"album":0,"singer":0,"tagSong":1,"mvSong":0,"bestShow":1,"songlist":0,"lyricSong":0}"""
        val url = "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1" +
            "&searchSwitch=${encodeUriComponent(switchJson)}&pageSize=30&text=${encodeUriComponent(keyword)}" +
            "&pageNo=$page&sort=0&sid=USS"
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = url,
                headers = mapOf(
                    "uiVersion" to "A_music_3.6.1",
                    "deviceId" to deviceIdProvider(),
                    "timestamp" to time,
                    "sign" to mgSign(keyword, time, signSalt),
                    "channel" to "0146921",
                    "User-Agent" to "Mozilla/5.0 (Linux; U; Android 11.0.0; zh-cn; MI 11 Build/OPR1.170623.032) AppleWebKit/534.30 (KHTML, like Gecko) Version/4.0 Mobile Safari/534.30",
                ),
                timeoutMs = 15_000,
            ),
        )
        val data = resp.data.asObject()
        if (data.str("code") != "000000") {
            throw SourceException(
                "咪咕搜索失败: " + data.str("info").ifEmpty { data.str("code") },
                code = "MG_SEARCH_FAILED",
                raw = resp.data,
                url = url,
            )
        }
        val rawList = data.obj("songResultData").arr("resultList") ?: emptyList()
        val seen = mutableSetOf<String>()
        val items = mutableListOf<SongItem>()
        for (entry in rawList) {
            val songs: List<JsonElement> = when (entry) {
                is JsonArray -> entry
                else -> listOf(entry)
            }
            for (songEl in songs) {
                val song = songEl.asObject() ?: continue
                val rid = song.str("songId")
                if (rid.isEmpty() || !seen.add(rid)) continue
                val durationSeconds = song.num("duration") ?: 0.0
                items += SongItem(
                    source = "mg",
                    rid = rid,
                    name = song.str("name"),
                    artist = artistNames(song.arr("singerList")),
                    album = song.str("album"),
                    pic = cover(song),
                    duration = formatDuration(durationSeconds),
                    durationSeconds = durationSeconds,
                    quality = parseQuality(song.arr("audioFormats")),
                )
            }
        }
        val total = data.num("resultNum")?.toLong()?.takeIf { it != 0L }
            ?: data.obj("songResultData").num("totalCount")?.toLong()?.takeIf { it != 0L }
        return SearchResult(
            source = "mg",
            page = page,
            total = total,
            count = items.size,
            items = items,
            method = "mg-jadeite-search",
        )
    }

    private fun artistNames(singers: List<JsonElement>?): String =
        singers.orEmpty().mapNotNull { el ->
            val s = el.asObject()
            (s.str("name").ifEmpty { s.str("singerName") }).takeIf { it.isNotEmpty() }
        }.joinToString(" / ")

    private fun cover(song: JsonObject): String {
        for (key in listOf("img3", "img2", "img1")) {
            val v = song.str(key)
            if (v.isNotEmpty()) {
                return if (v.startsWith("http")) v else "http://d.musicapp.migu.cn$v"
            }
        }
        return ""
    }

    private fun parseQuality(formats: List<JsonElement>?): List<QualityOption> {
        val map = mapOf(
            "PQ" to ("standard" to "普通音质MP3"),
            "HQ" to ("exhigh" to "高音质MP3"),
            "SQ" to ("lossless" to "无损音质FLAC"),
            "ZQ24" to ("jymaster" to "超清母带FLAC"),
            "Z3D" to ("atmos" to "全景声"),
        )
        val list = formats.orEmpty().mapNotNull { el ->
            val f = el.asObject() ?: return@mapNotNull null
            val hit = map[f.str("formatType")] ?: return@mapNotNull null
            val size = f.num("asize")?.takeIf { it != 0.0 } ?: f.num("isize") ?: 0.0
            if (size > 0) QualityOption(level = hit.first, quality = hit.second, size = formatBytes(size)) else null
        }
        return list.ifEmpty { listOf(QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小")) }
    }

    companion object {
        /** Migu request-signing salt. The real value is not published; fill it in locally. */
        const val MG_SIGN_SALT = ""

        /** Migu client device id. The real value is not published; fill it in locally. */
        const val MG_DEVICE_ID = ""

        fun mgSign(text: String, time: String, salt: String = MG_SIGN_SALT): String =
            md5Hex(text + salt + time)
    }
}
