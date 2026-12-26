package com.mutesee.core.source.sources

import com.mutesee.core.source.QualityOption
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.fetchJson
import com.mutesee.core.source.util.arr
import com.mutesee.core.source.util.asArray
import com.mutesee.core.source.util.asObject
import com.mutesee.core.source.util.formatBytes
import com.mutesee.core.source.util.formatDuration
import com.mutesee.core.source.util.md5Hex
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.str
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

object EapiCrypto {
    private val key = "e82ckenh8dichen8".toByteArray(Charsets.UTF_8)

    fun encrypt(url: String, data: String): String {
        val digest = md5Hex("nobody" + url + "use" + data + "md5forencrypt")
        val raw = "$url-36cd479b6b5-$data-36cd479b6b5-$digest"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val encrypted = cipher.doFinal(raw.toByteArray(Charsets.UTF_8))
        return encrypted.joinToString("") { b ->
            (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
        }
    }
}

class WySource(private val transport: HttpTransport) {
    suspend fun search(keyword: String, page: Int = 1): SearchResult {
        val offset = (page - 1) * 30
        val payload = buildJsonObject {
            put("s", JsonPrimitive(keyword))
            put("type", JsonPrimitive(1))
            put("limit", JsonPrimitive(30))
            put("total", JsonPrimitive(true))
            put("offset", JsonPrimitive(offset))
        }.toString()
        var data: JsonObject? = null
        var lastError: String? = null
        for (attempt in 0 until 3) {
            try {
                val response = eapiRequest("/api/cloudsearch/pc", payload)
                if (response?.get("result") is JsonObject) {
                    data = response
                    break
                }
                lastError = response.str("message").ifEmpty { response.str("msg") }
                    .ifEmpty { "网易云搜索触发风控" }
            } catch (e: Exception) {
                lastError = e.message
            }
            if (attempt < 2) delay(400L * (attempt + 1))
        }
        val result = data.obj("result")
        if (result == null) {
            val typed = try {
                eapiRequest(
                    "/api/search/song/list/page",
                    buildJsonObject {
                        put("keyword", JsonPrimitive(keyword))
                        put("needCorrect", JsonPrimitive("1"))
                        put("channel", JsonPrimitive("typing"))
                        put("offset", JsonPrimitive(offset))
                        put("scene", JsonPrimitive("normal"))
                        put("total", JsonPrimitive(true))
                        put("limit", JsonPrimitive(30))
                    }.toString(),
                )
            } catch (e: Exception) {
                throw SourceException(
                    "网易云搜索失败: ${lastError ?: e.message}",
                    code = "WY_SEARCH_FAILED",
                    cause = e,
                )
            }
            val typedData = typed?.get("data")
            val songs = (typedData as? JsonObject)?.get("resources") as? JsonArray
                ?: (typedData as? JsonArray)
                ?: JsonArray(emptyList())
            if (songs.isNotEmpty()) return normalizeList(songs, page, typed)
            throw SourceException(
                "网易云搜索失败: ${lastError ?: typed.str("message").ifEmpty { "无结果" }}",
                code = "WY_SEARCH_FAILED",
                raw = typed,
            )
        }
        val songs = result.arr("songs") ?: emptyList()
        val items = songs.mapNotNull { el -> el.asObject()?.let { mapSong(it) } }
        return SearchResult(
            source = "wy",
            page = page,
            total = result.num("songCount")?.toLong()?.takeIf { it != 0L },
            count = items.size,
            items = items,
            method = "wy-eapi-cloudsearch",
        )
    }

    private suspend fun eapiRequest(apiPath: String, payloadJson: String): JsonObject? {
        val params = EapiCrypto.encrypt(apiPath, payloadJson)
        val resp = fetchJson(
            transport,
            HttpRequest(
                url = "http://interface.music.163.com/eapi/batch",
                method = "POST",
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36",
                    "Origin" to "https://music.163.com",
                    "Referer" to "https://music.163.com/",
                    "Accept" to "*/*",
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Cookie" to "os=pc; appver=2.9.7",
                ),
                body = "params=$params",
                timeoutMs = 15_000,
            ),
        )
        return resp.data as? JsonObject
    }

    private fun mapSong(song: JsonObject): SongItem {
        val al = song.obj("al") ?: song.obj("album") ?: JsonObject(emptyMap())
        val picBase = al.str("picUrl").ifEmpty { song.str("picUrl") }
        val pic = when {
            picBase.isEmpty() -> ""
            picBase.contains("?param=") -> picBase
            else -> "$picBase?param=300y300"
        }
        val dtRaw = song.num("dt")?.takeIf { it != 0.0 } ?: song.num("duration") ?: 0.0
        val seconds = dtRaw / 1000.0
        val alias = song["alia"] ?: song["alias"]
        val privilege = song.obj("privilege")
        val extra = buildJsonObject {
            if (alias != null) put("alias", alias)
            song["fee"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.let { put("fee", it) }
            if (privilege != null) {
                put("privilege", buildJsonObject {
                    privilege["maxBrLevel"]?.let { put("maxBrLevel", it) }
                    privilege["maxbr"]?.let { put("maxbr", it) }
                })
            }
        }
        return SongItem(
            source = "wy",
            rid = song.str("id"),
            name = song.str("name"),
            artist = artists(song["ar"] ?: song["artists"]),
            album = al.str("name"),
            pic = pic,
            duration = formatDuration(seconds),
            durationSeconds = Math.round(seconds).toDouble(),
            quality = parseQuality(song),
            extra = extra.toJsonOrNull(),
        )
    }

    private fun normalizeList(songs: JsonArray, page: Int, raw: JsonObject?): SearchResult {
        val items = songs.mapNotNull { el ->
            val s = el.asObject() ?: return@mapNotNull null
            val rid = s.str("id").ifEmpty { s.str("resourceId") }
            if (rid.isEmpty()) return@mapNotNull null
            val al = s.obj("al") ?: s.obj("album") ?: JsonObject(emptyMap())
            val dtRaw = s.num("dt")?.takeIf { it != 0.0 } ?: s.num("duration") ?: 0.0
            val seconds = dtRaw / 1000.0
            SongItem(
                source = "wy",
                rid = rid,
                name = s.str("name").ifEmpty { s.str("title") },
                artist = artists(s["ar"] ?: s["artists"] ?: s["singerList"]),
                album = al.str("name"),
                pic = al.str("picUrl"),
                duration = formatDuration(seconds),
                durationSeconds = Math.round(seconds).toDouble(),
                quality = parseQuality(s),
            )
        }
        return SearchResult(
            source = "wy",
            page = page,
            count = items.size,
            items = items,
            method = "wy-eapi-typed",
        )
    }

    private fun artists(value: JsonElement?): String {
        val list = value.asArray() ?: return ""
        return list.mapNotNull { el ->
            el.asObject().str("name").takeIf { it.isNotEmpty() }
        }.joinToString(" / ")
    }

    private fun parseQuality(song: JsonObject): List<QualityOption> {
        val list = mutableListOf<QualityOption>()
        fun add(key: String, level: String, quality: String) {
            val obj = song.obj(key) ?: return
            val size = obj.num("size") ?: 0.0
            if (size > 0) list += QualityOption(level = level, quality = quality, size = formatBytes(size))
        }
        add("l", "standard", "普通音质MP3")
        add("h", "exhigh", "高音质MP3")
        add("sq", "lossless", "无损音质FLAC")
        add("hr", "hires", "Hi-Res无损音质")
        if (list.isEmpty()) list += QualityOption(level = "standard", quality = "普通音质MP3", size = "未知大小")
        return list
    }

    private fun JsonObject.toJsonOrNull(): JsonObject? =
        if (isEmpty()) null else this
}
