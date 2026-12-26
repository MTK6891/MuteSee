package com.mutesee.core.source

import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.fetchJson
import com.mutesee.core.source.sources.EapiCrypto
import com.mutesee.core.source.util.arr
import com.mutesee.core.source.util.asObject
import com.mutesee.core.source.util.long
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Fetches extra audio-tag metadata for a song. Best-effort: every platform has a
 * different detail endpoint, some require login, and fields are frequently blank.
 * Failures and missing fields are returned as an empty/partial [TrackMeta] — never
 * an exception — so a download is never blocked by metadata lookup.
 */
class TrackMetaSource(private val transport: HttpTransport) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetch(song: SongItem): TrackMeta = try {
        when (song.source) {
            "wy" -> fetchNetease(song.rid)
            "kg" -> fetchKugou(song)
            "tx" -> fetchQq(song.rid)
            else -> TrackMeta()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        TrackMeta()
    }

    /** Netease detail via EAPI with a PC cookie (public endpoint returns redacted fields). */
    private suspend fun fetchNetease(rid: String): TrackMeta {
        val payload = buildJsonObject {
            put("c", JsonPrimitive("[{\"id\":$rid}]"))
            put("ids", JsonPrimitive("[$rid]"))
        }.toString()
        val params = EapiCrypto.encrypt("/api/v3/song/detail", payload)
        val response = fetchJson(
            transport,
            HttpRequest(
                url = "http://interface.music.163.com/eapi/batch",
                method = "POST",
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/60.0.3112.90 Safari/537.36",
                    "Origin" to "https://music.163.com",
                    "Referer" to "https://music.163.com/",
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Cookie" to "os=pc; appver=2.9.7",
                ),
                body = "params=$params",
                timeoutMs = 10_000,
            ),
        )
        val songs = (response.data as? JsonObject)?.get("songs") as? JsonArray ?: return TrackMeta()
        val song = songs.firstOrNull()?.asObject() ?: return TrackMeta()
        val album = song.obj("album") ?: song.obj("al") ?: JsonObject(emptyMap())
        val publishTime = album.long("publishTime")
        val date = if (publishTime != null && publishTime > 0L) formatDate(publishTime) else album.str("date")
        val artists = song["artists"] as? JsonArray ?: song["ar"] as? JsonArray
        val artistNames = artists?.mapNotNull { (it.asObject()?.get("name") as? JsonPrimitive)?.contentOrNull }
            ?.filter { it.isNotBlank() }?.joinToString(" / ").orEmpty()
        val musicInfo = song.obj("musicInfo")
        return TrackMeta(
            albumArtist = album.obj("artist")?.str("name").orEmpty().ifBlank { artistNames },
            date = date,
            trackNumber = song.num("no")?.takeIf { it > 0 }?.toLong()?.toString().orEmpty(),
            discNumber = song.num("disc")?.takeIf { it > 0 }?.toLong()?.toString().orEmpty(),
            composer = musicInfo?.arr("composers")?.joinNames().orEmpty(),
            lyricist = musicInfo?.arr("lyricists")?.joinNames().orEmpty(),
            genre = song.str("genre"),
            copyright = song.str("copyrightId").ifBlank { song.str("crbt") },
            language = song.str("language"),
            comment = song.str("comment"),
        )
    }

    /** Kugou song detail via the public album/song info endpoint. */
    private suspend fun fetchKugou(song: SongItem): TrackMeta {
        val hash = song.rid
        val body = get("https://wwwapi.kugou.com/yy/index.php?r=play/getdata&hash=$hash&album_id=0")
        val root = json.parseToJsonElement(body).asObject() ?: return TrackMeta()
        val data = root.obj("data") ?: return TrackMeta()
        val authors = data.str("authors").orEmpty()
        return TrackMeta(
            albumArtist = authors,
            // Release date is not reliably exposed by Kugou's public endpoint; left blank
            // so the manual edit entry point can fill it in.
            trackNumber = data.num("track_number")?.takeIf { it > 0 }?.toLong()?.toString().orEmpty(),
            composer = data.str("composer").orEmpty(),
            lyricist = data.str("lyricist").orEmpty(),
            comment = data.str("intro").orEmpty(),
        )
    }

    /** QQ song detail via the public songinfo endpoint. */
    private suspend fun fetchQq(rid: String): TrackMeta {
        val body = get("https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?songmid=$rid&format=json")
        val root = json.parseToJsonElement(body).asObject() ?: return TrackMeta()
        val data = (root["data"] as? JsonArray)?.firstOrNull()?.asObject() ?: return TrackMeta()
        val album = data.obj("album") ?: JsonObject(emptyMap())
        return TrackMeta(
            date = album.str("time_public").orEmpty(),
            trackNumber = data.num("track")?.takeIf { it > 0 }?.toLong()?.toString().orEmpty(),
            discNumber = data.num("disc")?.takeIf { it > 0 }?.toLong()?.toString().orEmpty(),
            language = data.str("language").orEmpty(),
            genre = data.str("genre").orEmpty(),
        )
    }

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val response = transport.execute(
            HttpRequest(
                url = url,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36",
                    "Referer" to "https://y.qq.com/",
                ),
                timeoutMs = 10_000,
            ),
        )
        if (response.status !in 200..299) "" else response.body
    }

    private fun formatDate(epochMs: Long): String = try {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        fmt.format(Date(epochMs))
    } catch (_: Exception) {
        ""
    }

    private fun JsonArray.joinNames(): String = this.mapNotNull { element ->
        when (element) {
            is JsonPrimitive -> element.contentOrNull
            is JsonObject -> element.str("name").ifEmpty { element.str("text") }.ifEmpty { null }
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString(" / ")
}
