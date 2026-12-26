package com.mutesee.core.source.imports

import com.mutesee.core.source.SongItem
import java.net.URI
import java.net.URLDecoder

/** Platform ids match [com.mutesee.core.source.config.SourceConfig] ids. */
enum class ImportPlatform(val id: String) {
    WY("wy"),
    TX("tx"),
    KG("kg"),
    KW("kw"),
    QS("qs"),
}

enum class ImportKind { PLAYLIST, TRACK }

/** Reason a link could not be imported; the app maps each value to a localized message. */
enum class ImportFailure {
    NO_LINK,
    UNSUPPORTED_PLATFORM,
    UNSUPPORTED_LINK,
    INVALID_LINK,
    PRIVATE,
    EMPTY,
    NETWORK,
    TIMEOUT,
    PARSE,
    SERVER,
    /** Text playlist lines were parsed but none could be matched to a downloadable song. */
    NO_MATCH,
}

class ImportException(
    message: String,
    val failure: ImportFailure,
    cause: Throwable? = null,
) : Exception(message, cause)

/** A parsed public playlist or single track ready to merge into the recognise list. */
data class ImportedPlaylist(
    val platform: ImportPlatform,
    val kind: ImportKind,
    val title: String,
    val coverUrl: String,
    val sourceUrl: String,
    val songs: List<SongItem>,
    val totalCount: Int = songs.size,
) {
    val truncated: Boolean get() = totalCount > songs.size
}

/** What a music URL points at before any network request is made. */
sealed interface LinkTarget {
    val platform: ImportPlatform

    data class Direct(
        override val platform: ImportPlatform,
        val kind: ImportKind,
        val id: String,
        val hash: String = "",
        /** Non-empty when the target is a share page whose HTML must be scraped for a hash. */
        val pageUrl: String = "",
    ) : LinkTarget

    data class Short(override val platform: ImportPlatform) : LinkTarget

    /** A link on a supported platform that is not a playlist or a single track (album, artist…). */
    data class Unsupported(override val platform: ImportPlatform) : LinkTarget
}

/**
 * Pure link recognition for the five supported platforms. Keeps working whether the link is a
 * full web URL, a mobile share URL, a short link, or sits inside a longer share message.
 */
object LinkParsing {
    private val urlRegex = Regex("""https?://[A-Za-z0-9\-._~:/?#@!$&*+,;=%]+""", RegexOption.IGNORE_CASE)
    private val hex32 = Regex("[0-9A-Fa-f]{32}")

    /** First http(s) URL inside [text] with trailing sentence punctuation removed. */
    fun extractUrl(text: String): String? {
        val match = urlRegex.find(text) ?: return null
        val cleaned = match.value.trimEnd { it in ".,;:!?" }
        return cleaned.takeIf { it.length > "https://".length }
    }

    fun platformOf(rawUrl: String): ImportPlatform? {
        val parts = split(rawUrl) ?: return null
        return platformOf(parts.host, parts.path)
    }

    /** True when [text] carries a link on a supported platform (share target opens the import dialog). */
    fun looksSupported(text: String): Boolean {
        val url = extractUrl(text) ?: return false
        val target = parse(url) ?: return false
        return target !is LinkTarget.Unsupported
    }

    /** Parses [rawUrl] without touching the network; null when it is not a supported platform URL. */
    fun parse(rawUrl: String): LinkTarget? {
        val parts = split(rawUrl) ?: return null
        val platform = platformOf(parts.host, parts.path) ?: return null
        return when (platform) {
            ImportPlatform.WY -> parseWy(parts)
            ImportPlatform.TX -> parseTx(parts)
            ImportPlatform.KG -> parseKg(parts)
            ImportPlatform.KW -> parseKw(parts)
            ImportPlatform.QS -> parseQs(parts)
        }
    }

    internal fun resolve(base: String, location: String): String {
        val loc = location.trim()
        return when {
            loc.isEmpty() -> base
            loc.startsWith("http://", true) || loc.startsWith("https://", true) -> loc
            loc.startsWith("//") -> "https:$loc"
            else -> runCatching { URI(base).resolve(loc).toString() }.getOrDefault(loc)
        }
    }

    internal fun isHash(value: String): Boolean = hex32.matches(value)

    // ---- host and URL splitting ----

    private fun platformOf(host: String, path: String): ImportPlatform? = when {
        hostMatches(host, "music.163.com") || host == "163cn.tv" -> ImportPlatform.WY
        hostMatches(host, "music.qq.com") ||
            hostMatches(host, "y.qq.com") ||
            hostMatches(host, "c6.y.qq.com") ||
            hostMatches(host, "u6.y.qq.com") ||
            host == "c.y.qq.com" -> ImportPlatform.TX
        hostMatches(host, "kugou.com") -> ImportPlatform.KG
        hostMatches(host, "kuwo.cn") -> ImportPlatform.KW
        hostMatches(host, "qishui.com") ||
            hostMatches(host, "qishui.douyin.com") ||
            (hostMatches(host, "douyin.com") && path.lowercase().startsWith("/qishui")) -> ImportPlatform.QS
        else -> null
    }

    private fun hostMatches(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    private data class Parts(
        val host: String,
        val path: String,
        val query: String,
        val fragment: String,
    ) {
        val fragmentPath: String get() = fragment.substringBefore('?')

        val params: Map<String, String> by lazy {
            val merged = LinkedHashMap<String, String>()
            val fragmentQuery = when {
                '?' in fragment -> fragment.substringAfter('?')
                '/' !in fragment && '=' in fragment -> fragment
                else -> ""
            }
            parseQuery(fragmentQuery).forEach { (k, v) -> merged.putIfAbsent(k, v) }
            parseQuery(query).forEach { (k, v) -> merged[k] = v }
            merged
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val key = decode(pair.substringBefore('=')).lowercase()
            val value = decode(pair.substringAfter('=', ""))
            if (key.isNotEmpty()) out[key] = value
        }
        return out
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun split(rawUrl: String): Parts? {
        val trimmed = rawUrl.trim().trim('"', '\'', '<', '>', '(', ')', '“', '”')
        val schemeIdx = trimmed.indexOf("://")
        if (schemeIdx < 0) return null
        val scheme = trimmed.substring(0, schemeIdx).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = trimmed.substring(schemeIdx + 3)
        val hashIdx = rest.indexOf('#')
        val beforeHash = if (hashIdx >= 0) rest.substring(0, hashIdx) else rest
        val fragment = if (hashIdx >= 0) rest.substring(hashIdx + 1) else ""
        val queryIdx = beforeHash.indexOf('?')
        val hostPath = if (queryIdx >= 0) beforeHash.substring(0, queryIdx) else beforeHash
        val query = if (queryIdx >= 0) beforeHash.substring(queryIdx + 1) else ""
        val slashIdx = hostPath.indexOf('/')
        val hostRaw = if (slashIdx >= 0) hostPath.substring(0, slashIdx) else hostPath
        val path = if (slashIdx >= 0) hostPath.substring(slashIdx) else ""
        val host = hostRaw.substringAfterLast('@').substringBefore(':').lowercase().trimEnd('.')
        if (host.isEmpty()) return null
        return Parts(host, path, query, fragment)
    }

    // ---- per-platform shapes ----

    private fun digits(value: String?): String? = value?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

    private fun parseWy(parts: Parts): LinkTarget {
        val host = parts.host
        if (host == "163cn.tv") return LinkTarget.Short(ImportPlatform.WY)
        val path = (parts.path + "/" + parts.fragmentPath).lowercase()
        val params = parts.params
        val id = digits(params["id"])
            ?: Regex("/(?:playlist|toplist|song)/(\\d+)").find(path)?.groupValues?.get(1)
        return when {
            id != null && (path.contains("playlist") || path.contains("toplist")) ->
                LinkTarget.Direct(ImportPlatform.WY, ImportKind.PLAYLIST, id)
            id != null && path.contains("song") ->
                LinkTarget.Direct(ImportPlatform.WY, ImportKind.TRACK, id)
            else -> LinkTarget.Unsupported(ImportPlatform.WY)
        }
    }

    private fun parseTx(parts: Parts): LinkTarget {
        val host = parts.host
        val rawPath = parts.path + "/" + parts.fragmentPath
        val path = rawPath.lowercase()
        if ((host == "c6.y.qq.com" || host == "u6.y.qq.com") &&
            (path.contains("base/fcgi-bin/u") || path.contains("/cgi-bin/u"))
        ) {
            return LinkTarget.Short(ImportPlatform.TX)
        }
        val params = parts.params
        Regex("/playlist/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.TX, ImportKind.PLAYLIST, match.groupValues[1])
        }
        if (path.contains("taoge") || path.contains("playlist")) {
            val id = digits(params["id"]) ?: digits(params["disstid"])
            if (id != null) return LinkTarget.Direct(ImportPlatform.TX, ImportKind.PLAYLIST, id)
        }
        // Song mids are case sensitive, so take them from the original path.
        rawAfter(rawPath, path, "/songdetail/")?.let { mid ->
            return LinkTarget.Direct(ImportPlatform.TX, ImportKind.TRACK, mid)
        }
        rawAfter(rawPath, path, "/song/")?.let { mid ->
            return LinkTarget.Direct(ImportPlatform.TX, ImportKind.TRACK, mid)
        }
        return LinkTarget.Unsupported(ImportPlatform.TX)
    }

    /** Reads an alphanumeric id after [marker] (matched case-insensitively) from the original path. */
    private fun rawAfter(rawPath: String, lowerPath: String, marker: String): String? {
        val idx = lowerPath.indexOf(marker)
        if (idx < 0) return null
        val start = idx + marker.length
        var end = start
        while (end < rawPath.length && rawPath[end].isLetterOrDigit()) end++
        return rawPath.substring(start, end).takeIf { it.isNotEmpty() }
    }

    private fun parseKg(parts: Parts): LinkTarget {
        val host = parts.host
        if (host == "t1.kugou.com") return LinkTarget.Short(ImportPlatform.KG)
        val rawPath = parts.path + "/" + parts.fragmentPath
        val path = rawPath.lowercase()
        val params = parts.params
        Regex("/special/single/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.KG, ImportKind.PLAYLIST, match.groupValues[1])
        }
        Regex("/plist/list/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.KG, ImportKind.PLAYLIST, match.groupValues[1])
        }
        rawAfter(rawPath, path, "/mixsong/")?.let { code ->
            return LinkTarget.Direct(ImportPlatform.KG, ImportKind.TRACK, code)
        }
        val hash = (params["hash"] ?: "").takeIf { isHash(it) }
        if (hash != null) {
            return LinkTarget.Direct(ImportPlatform.KG, ImportKind.TRACK, hash.uppercase(), hash = hash.uppercase())
        }
        if (path.contains("/share/song.html")) {
            return LinkTarget.Direct(
                ImportPlatform.KG,
                ImportKind.TRACK,
                params["id"] ?: params["chain"] ?: "share",
                pageUrl = buildUrl(parts),
            )
        }
        return LinkTarget.Unsupported(ImportPlatform.KG)
    }

    private fun parseKw(parts: Parts): LinkTarget {
        val path = (parts.path + "/" + parts.fragmentPath).lowercase()
        val params = parts.params
        Regex("/playlist_detail/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.KW, ImportKind.PLAYLIST, match.groupValues[1])
        }
        Regex("/play_detail/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.KW, ImportKind.TRACK, match.groupValues[1])
        }
        if (path.contains("playlist")) {
            val pid = digits(params["pid"]) ?: digits(params["id"])
            if (pid != null) return LinkTarget.Direct(ImportPlatform.KW, ImportKind.PLAYLIST, pid)
        }
        if (path.contains("play")) {
            val rid = digits(params["rid"]) ?: digits(params["mid"]) ?: digits(params["id"])
            if (rid != null) return LinkTarget.Direct(ImportPlatform.KW, ImportKind.TRACK, rid)
        }
        return LinkTarget.Unsupported(ImportPlatform.KW)
    }

    private fun parseQs(parts: Parts): LinkTarget {
        val host = parts.host
        val path = (parts.path + "/" + parts.fragmentPath).lowercase()
        if ((host == "qishui.douyin.com" || host == "www.qishui.com" || host == "qishui.com") &&
            path.startsWith("/s/")
        ) {
            return LinkTarget.Short(ImportPlatform.QS)
        }
        val params = parts.params
        digits(params["playlist_id"])?.let { pid ->
            return LinkTarget.Direct(ImportPlatform.QS, ImportKind.PLAYLIST, pid)
        }
        digits(params["track_id"])?.let { tid ->
            return LinkTarget.Direct(ImportPlatform.QS, ImportKind.TRACK, tid)
        }
        Regex("/qishui/song/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.QS, ImportKind.TRACK, match.groupValues[1])
        }
        Regex("/qishui/playlist/(\\d+)").find(path)?.let { match ->
            return LinkTarget.Direct(ImportPlatform.QS, ImportKind.PLAYLIST, match.groupValues[1])
        }
        return LinkTarget.Unsupported(ImportPlatform.QS)
    }

    private fun buildUrl(parts: Parts): String {
        val scheme = "https"
        val query = if (parts.query.isEmpty()) "" else "?${parts.query}"
        val fragment = if (parts.fragment.isEmpty()) "" else "#${parts.fragment}"
        return "$scheme://${parts.host}${parts.path}$query$fragment"
    }
}

internal fun formatSongDuration(seconds: Double?): String {
    val s = seconds?.takeIf { it > 0.0 }?.let { Math.round(it) } ?: return ""
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

internal fun httpsUrl(url: String): String = url.trim().let {
    when {
        it.startsWith("http://", ignoreCase = true) -> "https://" + it.substring(7)
        else -> it
    }
}
