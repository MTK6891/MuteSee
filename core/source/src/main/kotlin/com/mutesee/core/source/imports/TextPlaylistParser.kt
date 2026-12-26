package com.mutesee.core.source.imports

import com.mutesee.core.source.util.ChineseText

/** One song parsed from a pasted text list, a `.txt` file or an `.m3u` playlist. */
data class TextPlaylistSong(
    val title: String,
    val artist: String = "",
    val durationSeconds: Double? = null,
)

/** Result of [TextPlaylistParser.parse]; [totalCount] can exceed [songs] when capped. */
data class TextPlaylistResult(
    val title: String,
    val songs: List<TextPlaylistSong>,
    val totalCount: Int = songs.size,
) {
    val truncated: Boolean get() = totalCount > songs.size
}

/**
 * Parses plain song lists and m3u playlists without touching the network.
 *
 * Supported lines:
 * - `歌名 - 歌手` (also `–`, `—` or a tab between them), optional leading `1.` / `1、` index;
 * - `#EXTINF:<seconds>,歌手 - 歌名` (standard m3u order, artist first);
 * - `#PLAYLIST:<name>` sets the playlist title; every other `#` line is ignored;
 * - blank lines and duplicates (same title + artist) are skipped.
 */
object TextPlaylistParser {
    const val MAX_SONGS = 500
    const val MAX_INPUT_CHARS = 300_000

    private val INDEX_PREFIX = Regex("^\\s*\\d{1,3}\\s*[.、)．:：\\-]\\s*")
    private val BULLET_PREFIX = Regex("^[•·*\\-]\\s+")
    private val DASH_SEPARATOR = Regex("\\s+[\\-–—]\\s+")

    fun parse(rawText: String, fileName: String? = null): TextPlaylistResult {
        val text = rawText.removePrefix("\uFEFF").take(MAX_INPUT_CHARS)
        var title = fileName?.substringBeforeLast('.')?.trim().orEmpty()
        val songs = ArrayList<TextPlaylistSong>()
        val seen = HashSet<String>()

        fun add(song: TextPlaylistSong) {
            val key = dedupeKey(song)
            if (!seen.add(key)) return
            if (songs.size < MAX_SONGS) songs += song
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("http://", ignoreCase = true) ||
                line.startsWith("https://", ignoreCase = true)
            ) {
                // m3u media locations are not song names.
                return@forEach
            }
            if (line.startsWith("#")) {
                val upper = line.uppercase()
                when {
                    upper.startsWith("#PLAYLIST:") -> {
                        val name = line.substringAfter(':').trim()
                        if (name.isNotEmpty()) title = name
                    }
                    upper.startsWith("#EXTINF:") -> parseExtInf(line)?.let(::add)
                }
                return@forEach
            }
            parsePlainLine(line)?.let(::add)
        }
        return TextPlaylistResult(title = title, songs = songs, totalCount = seen.size)
    }

    private fun parseExtInf(line: String): TextPlaylistSong? {
        val body = line.substringAfter(':').trim()
        val comma = body.indexOf(',')
        if (comma < 0) return null
        val durationText = body.substring(0, comma).trim()
        val meta = body.substring(comma + 1).trim()
        if (meta.isEmpty()) return null
        val duration = durationText.toDoubleOrNull()?.takeIf { it > 0.0 }
        val match = DASH_SEPARATOR.find(meta)
        val (artist, title) = if (match != null) {
            meta.substring(0, match.range.first).trim() to meta.substring(match.range.last + 1).trim()
        } else {
            "" to meta
        }
        if (title.isEmpty()) return null
        return TextPlaylistSong(title = title, artist = artist, durationSeconds = duration)
    }

    private fun parsePlainLine(line: String): TextPlaylistSong? {
        var s = line
        s = s.replace(INDEX_PREFIX, "")
        s = s.replace(BULLET_PREFIX, "").trim()
        if (s.isEmpty()) return null
        val tab = s.indexOf('\t')
        val title: String
        val artist: String
        if (tab > 0) {
            // Tab-separated exports are "title<TAB>artist".
            title = s.substring(0, tab).trim()
            artist = s.substring(tab + 1).trim()
        } else {
            val match = DASH_SEPARATOR.find(s)
            if (match != null) {
                // Plain song lists follow the share-text convention: "title - artist".
                title = s.substring(0, match.range.first).trim()
                artist = s.substring(match.range.last + 1).trim()
            } else {
                title = s
                artist = ""
            }
        }
        if (title.isEmpty()) return null
        return TextPlaylistSong(title = title, artist = artist)
    }

    private fun dedupeKey(song: TextPlaylistSong): String =
        ChineseText.simplify(song.title).lowercase() + "|" + ChineseText.simplify(song.artist).lowercase()
}
