package com.mutesee.core.source.imports

import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpResponse
import com.mutesee.core.source.http.HttpTransport
import com.mutesee.core.source.http.JvmHttpTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imports a public playlist or single song from a share message / link on one of the five
 * platforms. Only anonymous public endpoints are used: no login, no cookies of the user, no
 * attempt to read private or paid-only content.
 */
class LinkImporter(
    private val transport: HttpTransport = JvmHttpTransport(),
    private val maxSongs: Int = MAX_SONGS,
) {
    /** Accepts a full share message ("分享xxx的歌单 https://…") or a bare URL. */
    suspend fun importFromText(text: String): ImportedPlaylist {
        val url = LinkParsing.extractUrl(text)
            ?: throw ImportException("No link found in the text", ImportFailure.NO_LINK)
        return importFromUrl(url)
    }

    suspend fun importFromUrl(rawUrl: String): ImportedPlaylist = withContext(Dispatchers.IO) {
        runImport(rawUrl)
    }

    private suspend fun runImport(rawUrl: String): ImportedPlaylist {
        val platform = LinkParsing.platformOf(rawUrl)
            ?: throw ImportException("Unsupported platform", ImportFailure.UNSUPPORTED_PLATFORM)
        var url = rawUrl.trim()
        var target = LinkParsing.parse(url)
            ?: throw ImportException("Unrecognized link", ImportFailure.UNSUPPORTED_LINK)
        var viaShort = false
        if (target is LinkTarget.Short) {
            viaShort = true
            url = resolveShort(url, platform)
            target = LinkParsing.parse(url)
                ?: throw ImportException("Short link target unrecognized", ImportFailure.INVALID_LINK)
        }
        if (target !is LinkTarget.Direct) {
            throw ImportException(
                "Unsupported link kind",
                if (viaShort) ImportFailure.INVALID_LINK else ImportFailure.UNSUPPORTED_LINK,
            )
        }
        val result = when (platform) {
            ImportPlatform.WY -> importWy(target, url)
            ImportPlatform.TX -> importTx(target, url)
            ImportPlatform.KG -> importKg(target, url)
            ImportPlatform.KW -> importKw(target, url)
            ImportPlatform.QS -> importQs(target, url)
        }
        val songs = result.songs.take(maxSongs)
        val total = maxOf(result.totalCount, result.songs.size)
        if (songs.isEmpty()) throw ImportException("No songs in link", ImportFailure.EMPTY)
        return result.copy(songs = songs, totalCount = total)
    }

    // ---- NetEase Cloud Music ----

    private suspend fun importWy(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        if (direct.kind == ImportKind.TRACK) {
            val resp = get("https://music.163.com/api/song/detail?ids=%5B${direct.id}%5D", ImportPlatform.WY)
            val song = ImportParsers.parseWySongs(resp.body).firstOrNull()
                ?: throw ImportException("wy song ${direct.id} is empty", ImportFailure.INVALID_LINK)
            return ImportedPlaylist(
                platform = ImportPlatform.WY,
                kind = ImportKind.TRACK,
                title = song.name,
                coverUrl = song.pic,
                sourceUrl = sourceUrl,
                songs = listOf(song),
                totalCount = 1,
            )
        }
        val body = fetchWyPlaylistBody(direct.id)
        val playlist = ImportParsers.parseWyPlaylist(body)
        val limit = playlist.totalCount.coerceAtMost(maxSongs).coerceAtLeast(1)
        var songs = playlist.tracks.take(maxSongs)
        if (playlist.trackIds.isNotEmpty() && songs.size < limit) {
            val wanted = playlist.trackIds.take(maxSongs)
            val byId = fetchWySongs(wanted).associateBy { it.rid }
            val ordered = wanted.mapNotNull { byId[it] }
            if (ordered.size > songs.size) songs = ordered
        }
        return ImportedPlaylist(
            platform = ImportPlatform.WY,
            kind = ImportKind.PLAYLIST,
            title = playlist.title,
            coverUrl = playlist.coverUrl,
            sourceUrl = sourceUrl,
            songs = songs,
            totalCount = maxOf(playlist.totalCount, songs.size),
        )
    }

    /** The public playlist endpoint occasionally answers `code:-462`; one retry clears it. */
    private suspend fun fetchWyPlaylistBody(id: String): String {
        var lastError: ImportException? = null
        repeat(2) { attempt ->
            val resp = get(
                "https://music.163.com/api/v6/playlist/detail?id=$id&n=1000",
                ImportPlatform.WY,
            )
            try {
                val playlist = ImportParsers.parseWyPlaylist(resp.body)
                return resp.body
            } catch (e: ImportException) {
                if (e.failure == ImportFailure.SERVER && attempt == 0) {
                    lastError = e
                } else {
                    throw e
                }
            }
        }
        throw lastError ?: ImportException("wy playlist unavailable", ImportFailure.SERVER)
    }

    private suspend fun fetchWySongs(ids: List<String>): List<SongItem> {
        val out = ArrayList<SongItem>(ids.size)
        for (batch in ids.chunked(WY_DETAIL_BATCH)) {
            val resp = get(
                "https://music.163.com/api/song/detail?ids=%5B${batch.joinToString(",")}%5D",
                ImportPlatform.WY,
            )
            out += ImportParsers.parseWySongs(resp.body)
        }
        return out
    }

    // ---- QQ Music ----

    private suspend fun importTx(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        if (direct.kind == ImportKind.TRACK) {
            val body = """{"comm":{"ct":24,"cv":0},"req":{"module":"music.pf_song_detail_svr","method":"get_song_detail_yqq","param":{"song_mid":"${direct.id}"}}}"""
            val resp = execute(
                HttpRequest(
                    url = "https://u.y.qq.com/cgi-bin/musicu.fcg",
                    method = "POST",
                    headers = headersFor(ImportPlatform.TX) + ("Content-Type" to "application/json"),
                    body = body,
                ),
            )
            ensureOk(resp)
            val song = ImportParsers.parseTxSong(resp.body)
            return ImportedPlaylist(
                platform = ImportPlatform.TX,
                kind = ImportKind.TRACK,
                title = song.name,
                coverUrl = song.pic,
                sourceUrl = sourceUrl,
                songs = listOf(song),
                totalCount = 1,
            )
        }
        val songs = ArrayList<SongItem>()
        var title = ""
        var cover = ""
        var total = 0
        var offset = 0
        var guard = 0
        while (songs.size < maxSongs && guard < 12) {
            guard++
            val paging = if (offset > 0) "&song_begin=$offset" else ""
            val resp = get(
                "https://c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg?id=${direct.id}&format=json$paging",
                ImportPlatform.TX,
            )
            val page = ImportParsers.parseTxPlaylist(resp.body)
            if (page.title.isNotBlank()) title = page.title
            if (page.coverUrl.isNotBlank()) cover = page.coverUrl
            total = maxOf(total, page.total)
            if (page.songs.isEmpty()) break
            songs += page.songs
            if (songs.size >= total) break
            offset += page.songs.size
        }
        return ImportedPlaylist(
            platform = ImportPlatform.TX,
            kind = ImportKind.PLAYLIST,
            title = title,
            coverUrl = cover,
            sourceUrl = sourceUrl,
            songs = songs,
            totalCount = maxOf(total, songs.size),
        )
    }

    // ---- Kugou ----

    private suspend fun importKg(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        if (direct.kind == ImportKind.TRACK) return importKgTrack(direct, sourceUrl)
        val info = runCatching {
            val resp = get(
                "https://mobiles.kugou.com/api/v3/special/info?specialid=${direct.id}&version=8000",
                ImportPlatform.KG,
            )
            ImportParsers.parseKgSpecialInfo(resp.body)
        }.getOrNull()
        val songs = ArrayList<SongItem>()
        var total = 0
        var page = 1
        while (songs.size < maxSongs && page <= 10) {
            val resp = get(
                "https://mobiles.kugou.com/api/v3/special/song?specialid=${direct.id}&page=$page&pagesize=$KG_PAGE_SIZE&version=8000",
                ImportPlatform.KG,
            )
            val pg = ImportParsers.parseKgSpecial(resp.body)
            total = maxOf(total, pg.total)
            if (pg.songs.isEmpty()) break
            songs += pg.songs
            if (songs.size >= total) break
            page++
        }
        return ImportedPlaylist(
            platform = ImportPlatform.KG,
            kind = ImportKind.PLAYLIST,
            title = info?.title.orEmpty(),
            coverUrl = info?.coverUrl.orEmpty(),
            sourceUrl = sourceUrl,
            songs = songs,
            totalCount = maxOf(total, songs.size),
        )
    }

    private suspend fun importKgTrack(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        val song = when {
            direct.pageUrl.isNotBlank() -> {
                val html = get(direct.pageUrl, ImportPlatform.KG).body
                val hash = ImportParsers.parseKgShareHash(html)
                    ?: throw ImportException("kg share page has no song hash", ImportFailure.PARSE)
                fetchKgSongInfo(hash)
            }
            direct.hash.isNotBlank() -> fetchKgSongInfo(direct.hash)
            else -> {
                val resp = get("https://www.kugou.com/mixsong/${direct.id}.html", ImportPlatform.KG)
                val parsed = ImportParsers.parseKgMixSong(resp.body, direct.id)
                runCatching { fetchKgSongInfo(parsed.rid, parsed) }.getOrElse { parsed }
            }
        }
        return ImportedPlaylist(
            platform = ImportPlatform.KG,
            kind = ImportKind.TRACK,
            title = song.name,
            coverUrl = song.pic,
            sourceUrl = sourceUrl,
            songs = listOf(song),
            totalCount = 1,
        )
    }

    private suspend fun fetchKgSongInfo(hash: String, fallback: SongItem? = null): SongItem {
        val resp = get(
            "https://mobiles.kugou.com/api/v3/song/info?hash=${hash.uppercase()}&version=8000",
            ImportPlatform.KG,
        )
        return ImportParsers.parseKgSongInfo(resp.body, hash, fallback)
    }

    // ---- Kuwo ----

    private suspend fun importKw(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        if (direct.kind == ImportKind.TRACK) {
            val resp = get(
                "https://m.kuwo.cn/newh5app/wapi/api/www/music/musicInfo?mid=${direct.id}&httpsStatus=1",
                ImportPlatform.KW,
            )
            val song = ImportParsers.parseKwSong(resp.body)
            return ImportedPlaylist(
                platform = ImportPlatform.KW,
                kind = ImportKind.TRACK,
                title = song.name,
                coverUrl = song.pic,
                sourceUrl = sourceUrl,
                songs = listOf(song),
                totalCount = 1,
            )
        }
        val songs = ArrayList<SongItem>()
        var title = ""
        var cover = ""
        var total = 0
        var page = 1
        while (songs.size < maxSongs && page <= 10) {
            val resp = get(
                "https://m.kuwo.cn/newh5app/wapi/api/www/playlist/playListInfo?pid=${direct.id}&pn=$page&rn=$KW_PAGE_SIZE",
                ImportPlatform.KW,
            )
            val pg = ImportParsers.parseKwPlaylistPage(resp.body)
            if (page == 1) {
                title = pg.title
                cover = pg.coverUrl
                total = pg.total
            }
            if (pg.songs.isEmpty()) break
            songs += pg.songs
            if (total > 0 && songs.size >= total) break
            if (total <= 0 && pg.songs.size < KW_PAGE_SIZE) break
            page++
        }
        return ImportedPlaylist(
            platform = ImportPlatform.KW,
            kind = ImportKind.PLAYLIST,
            title = title,
            coverUrl = cover,
            sourceUrl = sourceUrl,
            songs = songs,
            totalCount = maxOf(total, songs.size),
        )
    }

    // ---- Soda Music ----

    private suspend fun importQs(direct: LinkTarget.Direct, sourceUrl: String): ImportedPlaylist {
        val target = if (direct.kind == ImportKind.TRACK) {
            "https://www.qishui.com/share/track?track_id=${direct.id}"
        } else {
            "https://www.qishui.com/share/playlist?playlist_id=${direct.id}"
        }
        val resp = get(target, ImportPlatform.QS)
        return ImportParsers.parseQsPage(resp.body, sourceUrl)
    }

    // ---- HTTP plumbing ----

    private suspend fun get(url: String, platform: ImportPlatform): HttpResponse {
        val resp = execute(HttpRequest(url, headers = headersFor(platform)))
        ensureOk(resp)
        return resp
    }

    private suspend fun execute(request: HttpRequest): HttpResponse {
        var attempt = 0
        while (true) {
            try {
                val resp = transport.execute(request)
                if ((resp.status == 429 || resp.status >= 500) && attempt < MAX_RETRIES) {
                    attempt++
                    continue
                }
                return resp
            } catch (e: SourceException) {
                if ((e.code == "TIMEOUT" || e.code == "NETWORK") && attempt < MAX_RETRIES) {
                    attempt++
                    continue
                }
                throw mapSource(e)
            }
        }
    }

    private fun ensureOk(resp: HttpResponse) {
        when {
            resp.status == 400 || resp.status == 404 || resp.status == 410 ->
                throw ImportException("HTTP ${resp.status}", ImportFailure.INVALID_LINK)
            resp.status == 401 || resp.status == 403 ->
                throw ImportException("HTTP ${resp.status}", ImportFailure.PRIVATE)
            resp.status !in 200..299 ->
                throw ImportException("HTTP ${resp.status}", ImportFailure.SERVER)
        }
    }

    /** Follows short-link redirects manually (up to 5 hops) and returns the final URL. */
    private suspend fun resolveShort(start: String, platform: ImportPlatform): String {
        var current = start
        for (hop in 0 until MAX_REDIRECTS) {
            val resp = execute(
                HttpRequest(current, headers = headersFor(platform), followRedirects = false),
            )
            val location = resp.headers.entries
                .firstOrNull { it.key.equals("Location", ignoreCase = true) }
                ?.value
                ?.trim()
                .orEmpty()
            if (resp.status !in 300..399 || location.isBlank()) {
                ensureOk(resp)
                return current
            }
            val next = LinkParsing.resolve(current, location)
            if (LinkParsing.parse(next) is LinkTarget.Direct) return next
            current = next
        }
        throw ImportException("Too many redirects", ImportFailure.INVALID_LINK)
    }

    private fun headersFor(platform: ImportPlatform): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = if (platform == ImportPlatform.QS) MOBILE_UA else DESKTOP_UA
        headers["Accept"] = "application/json,text/html,application/xhtml+xml,*/*;q=0.8"
        headers["Accept-Language"] = "zh-CN,zh;q=0.9,en;q=0.6"
        when (platform) {
            ImportPlatform.WY -> {
                headers["Referer"] = "https://music.163.com/"
                headers["Cookie"] = "os=pc; appver=2.9.7"
            }
            ImportPlatform.TX -> headers["Referer"] = "https://y.qq.com/"
            ImportPlatform.KG -> headers["Referer"] = "https://www.kugou.com/"
            ImportPlatform.KW -> headers["Referer"] = "https://m.kuwo.cn/"
            ImportPlatform.QS -> headers["Referer"] = "https://www.qishui.com/"
        }
        return headers
    }

    private fun mapSource(e: SourceException): ImportException = when (e.code) {
        "TIMEOUT" -> ImportException("Request timed out", ImportFailure.TIMEOUT, e)
        "INVALID_JSON" -> ImportException("Invalid response", ImportFailure.PARSE, e)
        else -> ImportException("Network error", ImportFailure.NETWORK, e)
    }

    companion object {
        const val MAX_SONGS = 500
        private const val MAX_REDIRECTS = 5
        private const val MAX_RETRIES = 1
        private const val WY_DETAIL_BATCH = 150
        private const val KG_PAGE_SIZE = 100
        private const val KW_PAGE_SIZE = 100
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
