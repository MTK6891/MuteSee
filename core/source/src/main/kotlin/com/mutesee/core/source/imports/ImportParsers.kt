package com.mutesee.core.source.imports

import com.mutesee.core.source.SongItem
import com.mutesee.core.source.util.arr
import com.mutesee.core.source.util.asObject
import com.mutesee.core.source.util.bool
import com.mutesee.core.source.util.int
import com.mutesee.core.source.util.num
import com.mutesee.core.source.util.obj
import com.mutesee.core.source.util.primitiveContent
import com.mutesee.core.source.util.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Pure response parsers for the five platforms' public playlist and song endpoints.
 * Everything here is deterministic and unit-tested without a network.
 */
object ImportParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class WyPlaylist(
        val title: String,
        val coverUrl: String,
        val trackIds: List<String>,
        val tracks: List<SongItem>,
        val totalCount: Int,
    )

    data class TxPlaylist(
        val title: String,
        val coverUrl: String,
        val total: Int,
        val songs: List<SongItem>,
    )

    data class KgPage(val total: Int, val songs: List<SongItem>)

    data class KgInfo(val title: String, val coverUrl: String)

    data class KwPlaylistPage(
        val title: String,
        val coverUrl: String,
        val total: Int,
        val songs: List<SongItem>,
    )

    // ---- NetEase Cloud Music (wy) ----

    fun parseWyPlaylist(text: String): WyPlaylist {
        val root = objectOf(text)
        val code = root.int("code")
        if (code != null && code != 200) throw wyError(code)
        val playlist = root.obj("playlist")
            ?: throw ImportException("wy playlist missing", ImportFailure.INVALID_LINK)
        val trackIds = (playlist.arr("trackIds") ?: JsonArray(emptyList()))
            .mapNotNull { it.asObject()?.str("id")?.takeIf(String::isNotBlank) }
        val tracks = (playlist.arr("tracks") ?: JsonArray(emptyList()))
            .mapNotNull { songFromWy(it.asObject()) }
        val total = maxOf(trackIds.size, playlist.int("trackCount") ?: 0, tracks.size)
        return WyPlaylist(
            title = playlist.str("name"),
            coverUrl = httpsUrl(playlist.str("coverImgUrl")),
            trackIds = trackIds,
            tracks = tracks,
            totalCount = total,
        )
    }

    fun parseWySongs(text: String): List<SongItem> {
        val root = objectOf(text)
        val code = root.int("code")
        if (code != null && code != 200) throw wyError(code)
        val songs = root.arr("songs") ?: throw ImportException("wy songs missing", ImportFailure.PARSE)
        return songs.mapNotNull { songFromWy(it.asObject()) }
    }

    private fun wyError(code: Int): ImportException = when (code) {
        404 -> ImportException("wy code=404", ImportFailure.INVALID_LINK)
        401, 403 -> ImportException("wy code=$code", ImportFailure.PRIVATE)
        else -> ImportException("wy code=$code", ImportFailure.SERVER)
    }

    private fun songFromWy(o: JsonObject?): SongItem? {
        if (o == null) return null
        val id = o.str("id").ifBlank { o.str("rid") }
        val name = o.str("name").ifBlank { o.str("title") }
        if (id.isBlank() || name.isBlank()) return null
        val artists = (o.arr("artists") ?: o.arr("ar"))
            ?.mapNotNull { it.asObject()?.str("name")?.takeIf(String::isNotBlank) }
            ?.joinToString("/")
            .orEmpty()
        val albumObj = o.obj("album") ?: o.obj("al")
        val album = albumObj.str("name")
        val pic = httpsUrl(albumObj.str("picUrl").ifBlank { o.str("picUrl") })
        val ms = o.num("duration") ?: o.num("dt") ?: 0.0
        return songItem("wy", id, name, artists, album, pic, ms.takeIf { it > 0 }?.div(1000.0))
    }

    // ---- QQ Music (tx) ----

    fun parseTxPlaylist(text: String): TxPlaylist {
        val root = objectOf(text)
        val code = root.int("code")
        if (code != null && code != 0) {
            throw ImportException("tx code=$code", if (code == -1) ImportFailure.INVALID_LINK else ImportFailure.SERVER)
        }
        val cd = root.obj("data")?.arr("cdlist")?.firstOrNull()?.asObject()
            ?: throw ImportException("tx cdlist missing", ImportFailure.PRIVATE)
        val songs = (cd.arr("songlist") ?: JsonArray(emptyList()))
            .mapNotNull { songFromTx(it.asObject()) }
        val total = maxOf(cd.int("songnum") ?: 0, songs.size)
        return TxPlaylist(
            title = cd.str("dissname"),
            coverUrl = httpsUrl(cd.str("logo")),
            total = total,
            songs = songs,
        )
    }

    fun parseTxSong(text: String): SongItem {
        val root = objectOf(text)
        val req = root.obj("req")
        val reqCode = req.int("code")
        if (reqCode != null && reqCode != 0) {
            throw ImportException("tx req code=$reqCode", ImportFailure.INVALID_LINK)
        }
        val info = req.obj("data")?.obj("track_info")
            ?: throw ImportException("tx track_info missing", ImportFailure.INVALID_LINK)
        return songFromTx(info) ?: throw ImportException("tx track invalid", ImportFailure.INVALID_LINK)
    }

    private fun songFromTx(o: JsonObject?): SongItem? {
        if (o == null) return null
        val mid = o.str("songmid").ifBlank { o.str("mid") }
        val name = o.str("songname").ifBlank { o.str("name") }.ifBlank { o.str("title") }
        if (mid.isBlank() || name.isBlank()) return null
        val artist = (o.arr("singer") ?: o.arr("singers"))
            ?.mapNotNull { it.asObject()?.str("name")?.takeIf(String::isNotBlank) }
            ?.joinToString("/")
            .orEmpty()
        val albumObj = o.obj("album")
        val album = o.str("albumname").ifBlank { albumObj.str("name") }
        val albumMid = o.str("albummid").ifBlank { albumObj.str("mid") }
        val pic = if (albumMid.isNotBlank() && albumMid != "0") {
            "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
        } else {
            ""
        }
        val seconds = (o.num("interval") ?: albumObj.num("interval") ?: 0.0).takeIf { it > 0 }
        return songItem("tx", mid, name, artist, album, pic, seconds)
    }

    // ---- Kugou (kg) ----

    fun parseKgSpecial(text: String): KgPage {
        val root = objectOf(text)
        val status = root.int("status")
        if (status != null && status != 1) {
            throw ImportException("kg status=$status", ImportFailure.INVALID_LINK)
        }
        val data = root.obj("data") ?: throw ImportException("kg data missing", ImportFailure.INVALID_LINK)
        val songs = (data.arr("info") ?: JsonArray(emptyList()))
            .mapNotNull { songFromKg(it.asObject()) }
        return KgPage(total = maxOf(data.int("total") ?: 0, songs.size), songs = songs)
    }

    fun parseKgSpecialInfo(text: String): KgInfo {
        val root = objectOf(text)
        val data = root.obj("data") ?: throw ImportException("kg info missing", ImportFailure.PARSE)
        return KgInfo(
            title = data.str("specialname"),
            coverUrl = httpsUrl(data.str("imgurl").replace("{size}", "400")),
        )
    }

    /** Scrapes the desktop mix-song page (`/mixsong/{code}.html`) for its embedded song object. */
    fun parseKgMixSong(html: String, code: String): SongItem {
        val match = Regex("""var\s+dataFromSmarty\s*=\s*(\[.*?\])\s*[,;]""", RegexOption.DOT_MATCHES_ALL)
            .find(html)
            ?: throw ImportException("kg page has no song data", ImportFailure.PARSE)
        val arr = runCatching { json.parseToJsonElement(match.groupValues[1]) as? JsonArray }.getOrNull()
            ?: throw ImportException("kg page data invalid", ImportFailure.PARSE)
        val o = arr.firstOrNull()?.asObject()
            ?: throw ImportException("kg page data empty", ImportFailure.PARSE)
        val hash = o.str("hash").uppercase()
        if (!LinkParsing.isHash(hash)) {
            throw ImportException("kg hash missing for $code", ImportFailure.PARSE)
        }
        val audio = splitArtistTitle(o.str("audio_name"))
        val name = o.str("song_name").ifBlank { audio.second }
        val artist = o.str("author_name").ifBlank { audio.first }
        val ms = o.num("timelength") ?: 0.0
        return songItem(
            source = "kg",
            rid = hash,
            name = name,
            artist = artist,
            album = "",
            pic = "",
            seconds = (ms / 1000.0).takeIf { it > 0 },
        )
    }

    /** Finds the audio hash inside a mobile Kugou share page. */
    fun parseKgShareHash(html: String): String? =
        Regex("""["']?hash["']?\s*[:=]\s*["']([0-9A-Fa-f]{32})["']""").find(html)?.groupValues?.get(1)?.uppercase()
            ?: Regex("""hash=([0-9A-Fa-f]{32})""").find(html)?.groupValues?.get(1)?.uppercase()

    /** Merges `song/info` details (cover, duration, song name) onto a hash extracted from a page. */
    fun parseKgSongInfo(text: String, hash: String, fallback: SongItem? = null): SongItem {
        val root = objectOf(text)
        val data = root.obj("data") ?: throw ImportException("kg song info missing", ImportFailure.INVALID_LINK)
        val parts = splitArtistTitle(data.str("filename"))
        val name = data.str("songname").ifBlank { fallback?.name ?: parts.second }
        val artist = data.str("singername").ifBlank { fallback?.artist ?: parts.first }
        val pic = httpsUrl(data.str("imgurl").replace("{size}", "400"))
        val seconds = (data.num("duration") ?: 0.0).takeIf { it > 0 } ?: fallback?.durationSeconds
        return songItem(
            source = "kg",
            rid = hash.uppercase(),
            name = name,
            artist = artist,
            album = fallback?.album.orEmpty(),
            pic = pic,
            seconds = seconds,
        )
    }

    private fun songFromKg(o: JsonObject?): SongItem? {
        if (o == null) return null
        val hash = o.str("hash").uppercase()
        if (hash.isBlank()) return null
        val parts = splitArtistTitle(o.str("filename").ifBlank { o.str("audio_name") })
        val name = parts.second.ifBlank { o.str("song_name") }
        if (name.isBlank()) return null
        val artist = parts.first.ifBlank { o.str("author_name").ifBlank { o.str("singername") } }
        val seconds = (o.num("duration") ?: 0.0).takeIf { it > 0 }
        return songItem("kg", hash, name, artist, o.str("album_name"), "", seconds)
    }

    // ---- Kuwo (kw) ----

    fun parseKwPlaylistPage(text: String): KwPlaylistPage {
        val root = objectOf(text)
        val code = root.int("code")
        if (code != null && code != 200) {
            throw ImportException(
                "kw code=$code",
                if (code == 404 || code == -1) ImportFailure.INVALID_LINK else ImportFailure.SERVER,
            )
        }
        val data = root.obj("data") ?: throw ImportException("kw data missing", ImportFailure.INVALID_LINK)
        val songs = (data.arr("musicList") ?: JsonArray(emptyList()))
            .mapNotNull { songFromKw(it.asObject()) }
        val total = maxOf(data.int("total") ?: 0, songs.size)
        val cover = httpsUrl(
            data.str("img700")
                .ifBlank { data.str("img500") }
                .ifBlank { data.str("img300") }
                .ifBlank { data.str("img") },
        )
        return KwPlaylistPage(title = data.str("name"), coverUrl = cover, total = total, songs = songs)
    }

    fun parseKwSong(text: String): SongItem {
        val root = objectOf(text)
        val code = root.int("code")
        if (code != null && code != 200) {
            throw ImportException(
                "kw code=$code",
                if (code == 404 || code == -1) ImportFailure.INVALID_LINK else ImportFailure.SERVER,
            )
        }
        val data = root.obj("data") ?: throw ImportException("kw data missing", ImportFailure.INVALID_LINK)
        return songFromKw(data) ?: throw ImportException("kw song invalid", ImportFailure.INVALID_LINK)
    }

    private fun songFromKw(o: JsonObject?): SongItem? {
        if (o == null) return null
        val rid = o.str("rid").ifBlank { o.str("musicrid").removePrefix("MUSIC_") }
        val name = o.str("name")
        if (rid.isBlank() || name.isBlank()) return null
        val pic = httpsUrl(o.str("albumpic").ifBlank { o.str("pic") })
        val seconds = (o.num("duration") ?: 0.0).takeIf { it > 0 }
        return songItem("kw", rid, name, o.str("artist"), o.str("album"), pic, seconds)
    }

    // ---- Soda Music (qs) ----

    /** Extracts the `window._ROUTER_DATA = {...}` object with brace matching (JSON may contain braces in strings). */
    fun extractRouterData(html: String): JsonObject {
        val marker = Regex("""_ROUTER_DATA\s*=\s*""").find(html)
            ?: throw ImportException("qishui router data missing", ImportFailure.PARSE)
        val start = html.indexOf('{', marker.range.last + 1)
        if (start < 0) throw ImportException("qishui router data malformed", ImportFailure.PARSE)
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in start until html.length) {
            val c = html[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        end = i
                        break
                    }
                }
            }
        }
        if (end < 0) throw ImportException("qishui router data unterminated", ImportFailure.PARSE)
        val element = runCatching { json.parseToJsonElement(html.substring(start, end + 1)) }.getOrNull()
        return element as? JsonObject
            ?: throw ImportException("qishui router data invalid", ImportFailure.PARSE)
    }

    fun parseQsPage(html: String, sourceUrl: String): ImportedPlaylist {
        val data = extractRouterData(html)
        val loader = data.obj("loaderData") ?: throw ImportException("qishui loader data missing", ImportFailure.PARSE)

        loader.obj("track_page")?.let { page ->
            val option = page.obj("audioWithLyricsOption")
            if (page.bool("happenError") == true || option == null) {
                throw ImportException("qishui track unavailable", ImportFailure.INVALID_LINK)
            }
            val status = option.int("status_code")
            if (status != null && status != 0) {
                throw ImportException("qishui status=$status", ImportFailure.INVALID_LINK)
            }
            val id = option.str("track_id")
            val info = option.obj("trackInfo")
            val albumObj = info.obj("album")
            val name = option.str("trackName").ifBlank { info.str("name") }
            if (id.isBlank() || name.isBlank()) {
                throw ImportException("qishui track invalid", ImportFailure.INVALID_LINK)
            }
            val artist = info?.arr("artists")
                ?.mapNotNull { it.asObject()?.str("name")?.takeIf(String::isNotBlank) }
                ?.joinToString("/")
                ?.ifBlank { null }
                ?: option.str("artistName")
            val cover = httpsUrl(
                option.str("coverURL").ifBlank { qsCover(albumObj?.get("url_cover").asObject()) },
            )
            val seconds = (option.num("duration") ?: 0.0).normalizeSeconds()
            val song = songItem("qs", id, name, artist, albumObj.str("name"), cover, seconds)
            return ImportedPlaylist(
                platform = ImportPlatform.QS,
                kind = ImportKind.TRACK,
                title = name,
                coverUrl = cover,
                sourceUrl = sourceUrl,
                songs = listOf(song),
                totalCount = 1,
            )
        }

        loader.obj("playlist_page")?.let { page ->
            val info = page.obj("playlistInfo")
                ?: throw ImportException("qishui playlist missing", ImportFailure.INVALID_LINK)
            val cover = qsCover(info.obj("url_cover"))
            val medias = page.arr("medias") ?: JsonArray(emptyList())
            val songs = medias.mapNotNull { media ->
                songFromQsTrack(media.asObject()?.obj("entity")?.obj("track"), cover)
            }
            val total = maxOf(info.int("count_tracks") ?: 0, songs.size)
            return ImportedPlaylist(
                platform = ImportPlatform.QS,
                kind = ImportKind.PLAYLIST,
                title = info.str("title"),
                coverUrl = cover,
                sourceUrl = sourceUrl,
                songs = songs,
                totalCount = total,
            )
        }
        throw ImportException("qishui page has neither track nor playlist", ImportFailure.PARSE)
    }

    private fun songFromQsTrack(o: JsonObject?, fallbackCover: String): SongItem? {
        if (o == null) return null
        val id = o.str("id").ifBlank { o.str("track_id") }
        val name = o.str("name").ifBlank { o.str("trackName") }
        if (id.isBlank() || name.isBlank()) return null
        val artist = o.arr("artists")
            ?.mapNotNull { it.asObject()?.str("name")?.takeIf(String::isNotBlank) }
            ?.joinToString("/")
            ?.ifBlank { null }
            ?: o.str("artistName")
        val albumObj = o.obj("album")
        val cover = httpsUrl(o.str("coverURL").ifBlank { qsCover(albumObj?.get("url_cover").asObject()) })
            .ifBlank { fallbackCover }
        val seconds = (o.num("duration") ?: 0.0).normalizeSeconds()
        return songItem("qs", id, name, artist, albumObj.str("name"), cover, seconds)
    }

    /** Soda playlist entries carry milliseconds while the share page uses seconds. */
    private fun Double.normalizeSeconds(): Double? {
        if (this <= 0.0) return null
        return if (this > 10_000.0) this / 1000.0 else this
    }

    private fun qsCover(cover: JsonObject?): String {
        if (cover == null) return ""
        val base = cover.arr("urls")?.firstOrNull()?.primitiveContent() ?: return ""
        val uri = cover.str("uri")
        if (base.isBlank() || uri.isBlank()) return ""
        return httpsUrl("$base$uri~c5_375x375.jpg")
    }

    // ---- shared ----

    internal fun splitArtistTitle(raw: String): Pair<String, String> {
        val text = raw.trim()
        val idx = text.indexOf(" - ")
        return if (idx > 0 && idx + 3 < text.length) {
            text.substring(0, idx).trim() to text.substring(idx + 3).trim()
        } else {
            "" to text
        }
    }

    private fun songItem(
        source: String,
        rid: String,
        name: String,
        artist: String,
        album: String,
        pic: String,
        seconds: Double?,
    ): SongItem {
        val duration = seconds?.takeIf { it > 0.0 }
        return SongItem(
            source = source,
            rid = rid.trim(),
            name = name.trim(),
            artist = artist.trim(),
            album = album.trim(),
            pic = pic,
            duration = formatSongDuration(duration),
            durationSeconds = duration,
        )
    }

    private fun objectOf(text: String): JsonObject =
        (runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject)
            ?: throw ImportException("Invalid JSON response", ImportFailure.PARSE)
}
