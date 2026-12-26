package com.mutesee.core.source

import com.mutesee.core.source.http.HttpRequest
import com.mutesee.core.source.http.HttpTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder

/**
 * One word (or character) inside a line, with its own start/end time in milliseconds.
 * Used for verbatim / word-by-word lyrics (Kugou KRC, Netease YRC).
 */
data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

/** One line of lyrics; [timeMs] is 0 for songs that only come as plain text. */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    /** Word-level timings for verbatim lyrics; empty when only line-level sync is available. */
    val words: List<LyricWord> = emptyList(),
    /** End time of the line in ms (used by verbatim sources); 0 means unknown. */
    val endMs: Long = 0L,
) {
    val isVerbatim: Boolean get() = words.isNotEmpty()
}

/** Lyrics of a song, either line-synced ([timed]) or plain text. */
data class Lyrics(
    val lines: List<LyricLine>,
    val timed: Boolean,
    val provider: String,
    /** Translation lines when the platform provides them; empty otherwise. */
    val translatedLines: List<LyricLine> = emptyList(),
    /** True when at least one line carries word-level timings. */
    val verbatim: Boolean = false,
) {
    val hasTranslation: Boolean get() = translatedLines.isNotEmpty()
}

/** Result of parsing raw lyrics text. */
data class ParsedLyrics(val lines: List<LyricLine>, val timed: Boolean) {
    val isEmpty: Boolean get() = lines.isEmpty()
}

/**
 * Parser for the LRC format shared by every platform: `[mm:ss.xx] text`, optional
 * `[offset:ms]`, metadata tags such as `[ti:...]`, and multiple timestamps on one line.
 * Text without any timestamp is kept as plain (unsynced) lyrics.
 */
object LrcParser {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)]""", RegexOption.IGNORE_CASE)
    private val metaTag = Regex("""^\[(ti|ar|al|by|re|ve|au|tool|length|id|la|offset):.*]$""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedLyrics {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val offsetMs = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        for (line in text.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || metaTag.matches(trimmed)) continue
            val tags = timeTag.findAll(trimmed).toList()
            if (tags.isEmpty()) {
                if (!trimmed.startsWith("[")) plain.add(LyricLine(0L, decodeEntities(trimmed)))
                continue
            }
            val content = trimmed.substring(tags.last().range.last + 1).trim()
            if (content.isEmpty()) continue
            val decoded = decodeEntities(content)
            for (tag in tags) {
                val minutes = tag.groupValues[1].toLongOrNull() ?: continue
                val seconds = tag.groupValues[2].toLongOrNull() ?: continue
                val fraction = when (tag.groupValues[3].length) {
                    0 -> 0L
                    1 -> (tag.groupValues[3].toLongOrNull() ?: 0L) * 100L
                    2 -> (tag.groupValues[3].toLongOrNull() ?: 0L) * 10L
                    else -> tag.groupValues[3].take(3).toLongOrNull() ?: 0L
                }
                val time = ((minutes * 60L + seconds) * 1000L + fraction - offsetMs).coerceAtLeast(0L)
                timed.add(LyricLine(time, decoded))
            }
        }
        return when {
            timed.isNotEmpty() -> ParsedLyrics(timed.sortedBy { it.timeMs }, timed = true)
            plain.isNotEmpty() -> ParsedLyrics(plain, timed = false)
            else -> ParsedLyrics(emptyList(), timed = false)
        }
    }

    internal fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '&') {
                val semi = input.indexOf(';', startIndex = i + 1)
                if (semi > i + 1 && semi - i <= 10) {
                    val entity = input.substring(i + 1, semi)
                    val replacement = when {
                        entity == "amp" -> "&"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity.startsWith("#x") || entity.startsWith("#X") ->
                            entity.substring(2).toIntOrNull(16)?.let { codePoint(it) }
                        entity.startsWith("#") ->
                            entity.substring(1).toIntOrNull()?.let { codePoint(it) }
                        else -> null
                    }
                    if (replacement != null) {
                        out.append(replacement)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun codePoint(value: Int): String? =
        if (value in 0..Character.MAX_CODE_POINT) String(Character.toChars(value)) else null
}

/** Tiny base64 decoder so the engine stays free of Android-only APIs (minSdk 24). */
internal object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decode(input: String): ByteArray? {
        val values = IntArray(128) { -1 }
        ALPHABET.forEachIndexed { index, c -> values[c.code] = index }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in input) {
            if (c == '=' || c == '\n' || c == '\r' || c == ' ') continue
            val value = if (c.code < 128) values[c.code] else -1
            if (value < 0) return null
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}

/**
 * Finds line-synced lyrics for a song. Each platform has its own public lyric endpoint;
 * songs from platforms without one (汽水、咪咕、哔哩哔哩) fall back to a Kugou keyword match.
 * Failures return null — a song simply shows "no lyrics" instead of an error.
 */
internal class LyricsSource(
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class CacheEntry(val lyrics: Lyrics, val expiresAt: Long)

    private val cache = HashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetch(song: SongItem, verbatim: Boolean = false): Lyrics? {
        // Verbatim and plain lyrics are cached separately so switching the setting
        // never returns the wrong variant.
        val key = "${song.source}:${song.rid}:${if (verbatim) "v" else "n"}"
        synchronized(cache) {
            cache[key]?.let { entry ->
                if (entry.expiresAt > clock()) return entry.lyrics
                cache.remove(key)
            }
        }
        val lyrics = fetchFromSource(song, verbatim) ?: fetchFromKugou(song, useHash = false, verbatim = verbatim)
        if (lyrics != null) {
            synchronized(cache) { cache[key] = CacheEntry(lyrics, clock() + CACHE_TTL_MS) }
        }
        return lyrics
    }

    private suspend fun fetchFromSource(song: SongItem, verbatim: Boolean): Lyrics? = try {
        when (song.source) {
            "kw" -> fetchKuwo(song.rid)
            "wy" -> fetchNetease(song.rid, verbatim)
            "tx" -> fetchQq(song.rid)
            "kg" -> fetchFromKugou(song, useHash = true, verbatim = verbatim)
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun fetchKuwo(rid: String): Lyrics? {
        val root = parseObject(get("https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=$rid")) ?: return null
        val list = root.obj("data")?.arr("lrclist") ?: return null
        val lines = list.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val seconds = item.str("time")?.toDoubleOrNull() ?: return@mapNotNull null
            val text = item.str("lineLyric")?.trim().orEmpty()
            if (text.isEmpty()) null else LyricLine((seconds * 1000.0).toLong(), LrcParser.decodeEntities(text))
        }.sortedBy { it.timeMs }
        if (lines.isEmpty()) return null
        return Lyrics(lines, timed = true, provider = "kw")
    }

    private suspend fun fetchNetease(rid: String, verbatim: Boolean): Lyrics? {
        val root = parseObject(get("https://music.163.com/api/song/lyric?id=$rid&lv=-1&kv=-1&tv=-1")) ?: return null
        if (root["nolyric"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true) return null
        val translatedRaw = root.obj("tlyric")?.str("lyric").orEmpty()
        val translated = if (translatedRaw.isBlank()) emptyList() else LrcParser.parse(translatedRaw).lines

        if (verbatim) {
            // Netease exposes word-level lyrics in `yrc` (new) or `klyric` (legacy).
            val yrcRaw = root.obj("yrc")?.str("lyric").orEmpty()
                .ifBlank { root.obj("klyric")?.str("lyric").orEmpty() }
            if (yrcRaw.isNotBlank()) {
                val verbatimParsed = VerbatimLyrics.parseYrc(yrcRaw)
                // yrc uses [start,duration] line tags; translate to [mm:ss.xx] via parseKrcText-compatible path.
                if (!verbatimParsed.isEmpty) {
                    return Lyrics(
                        verbatimParsed.lines, timed = true, provider = "wy",
                        translatedLines = translated, verbatim = true,
                    )
                }
            }
        }

        val raw = root.obj("lrc")?.str("lyric") ?: return null
        if (raw.isBlank()) return null
        val parsed = LrcParser.parse(raw)
        if (parsed.isEmpty) return null
        return Lyrics(parsed.lines, parsed.timed, provider = "wy", translatedLines = translated)
    }

    private suspend fun fetchQq(rid: String): Lyrics? {
        val body = get(
            "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$rid&format=json&nobase64=1",
            mapOf("Referer" to "https://y.qq.com/"),
        )
        val root = parseObject(body) ?: return null
        val raw = root.str("lyric") ?: return null
        if (raw.isBlank()) return null
        val text = if ('[' in raw) raw else Base64Codec.decode(raw)?.decodeToString() ?: return null
        val parsed = LrcParser.parse(text)
        if (parsed.isEmpty) return null
        val transRaw = root.str("trans").orEmpty()
        val transText = when {
            transRaw.isBlank() -> ""
            '[' in transRaw -> transRaw
            else -> Base64Codec.decode(transRaw)?.decodeToString().orEmpty()
        }
        val translated = if (transText.isBlank()) emptyList() else LrcParser.parse(transText).lines
        return Lyrics(parsed.lines, parsed.timed, provider = "tx", translatedLines = translated)
    }

    private suspend fun fetchFromKugou(song: SongItem, useHash: Boolean, verbatim: Boolean): Lyrics? {
        val keyword = URLEncoder.encode(
            listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" "),
            "UTF-8",
        )
        val durationMs = song.durationSeconds?.times(1000)?.toLong() ?: 0L
        val hash = if (useHash && song.source == "kg") song.rid else ""
        val searchUrl = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi" +
            "&keyword=$keyword&duration=$durationMs&hash=$hash"
        val search = parseObject(get(searchUrl)) ?: return null
        val candidate = search.arr("candidates")?.firstOrNull() as? JsonObject ?: return null
        val id = candidate.str("id") ?: return null
        val accessKey = candidate.str("accesskey") ?: return null

        if (verbatim) {
            // KRC carries word-level timings; decrypt + parse, then fall back to LRC.
            val krcDownload = parseObject(
                get("https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$accessKey&fmt=krc&charset=utf8"),
            )
            val krcContent = krcDownload?.str("content")
            if (!krcContent.isNullOrBlank()) {
                val parsed = VerbatimLyrics.parseKrc(krcContent)
                if (!parsed.isEmpty && parsed.hasWords) {
                    return Lyrics(
                        parsed.lines, timed = true, provider = "kg",
                        translatedLines = parsed.translatedLines, verbatim = true,
                    )
                }
            }
        }

        val download = parseObject(
            get("https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$accessKey&fmt=lrc&charset=utf8"),
        ) ?: return null
        val encoded = download.str("content") ?: return null
        if (encoded.isBlank()) return null
        val text = Base64Codec.decode(encoded)?.decodeToString() ?: return null
        val parsed = LrcParser.parse(text)
        if (parsed.isEmpty) return null
        return Lyrics(parsed.lines, parsed.timed, provider = "kg")
    }

    private suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val request = HttpRequest(
            url = url,
            headers = buildMap {
                put("User-Agent", USER_AGENT)
                putAll(headers)
            },
        )
        val response = withContext(Dispatchers.IO) { transport.execute(request) }
        if (response.status !in 200..299) {
            throw SourceException("HTTP ${response.status}", code = "HTTP", status = response.status, url = url)
        }
        return response.body
    }

    private fun parseObject(body: String): JsonObject? = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        const val CACHE_TTL_MS = 30 * 60 * 1000L
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}
