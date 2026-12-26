package com.mutesee.core.source

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.io.ByteArrayInputStream

/**
 * Word-by-word (verbatim) lyric support ported from the Apache-2.0 Lyrico plugins
 * (Replica0110/Lyrico-Plugins). Two platforms expose word-level timings:
 *  - Kugou KRC: `<offset,duration,flag>text` inside `[start,duration]` lines, content is
 *    XOR-encrypted then zlib-compressed (base64 in the JSON response).
 *  - Netease YRC: `(start,duration,flag)text` inside `[start,duration]` lines, plain text.
 *
 * Everything here is pure JVM (no Android APIs) so it stays unit-testable.
 */
object VerbatimLyrics {

    /** XOR key used by Kugou KRC protection. */
    private val KRC_KEY = byteArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, -50, -46, 110, 105
    )

    /** Result of a verbatim parse: word-synced lines plus an optional translation track. */
    data class Parsed(
        val lines: List<LyricLine>,
        val translatedLines: List<LyricLine> = emptyList(),
    ) {
        val isEmpty: Boolean get() = lines.isEmpty()
        val hasWords: Boolean get() = lines.any { it.words.isNotEmpty() }
    }

    /**
     * Decrypt + parse a Kugou KRC response. [base64Content] is the `content` field from
     * `https://lyrics.kugou.com/download?...&fmt=krc`.
     */
    fun parseKrc(base64Content: String): Parsed {
        val decrypted = try {
            decryptKrc(base64Content)
        } catch (_: Exception) {
            return Parsed(emptyList())
        }
        return parseKrcText(decrypted)
    }

    /** Decrypt KRC payload: drop 4 header bytes, XOR with key, then zlib inflate. */
    internal fun decryptKrc(base64Content: String): String {
        val raw = base64Decode(base64Content) ?: return ""
        if (raw.size <= 4) return ""
        val body = raw.copyOfRange(4, raw.size)
        // xorBytes operates directly on the decoded body bytes with the cycling key.
        val xored = ByteArray(body.size)
        for (i in body.indices) {
            xored[i] = (body[i].toInt() xor KRC_KEY[i % KRC_KEY.size].toInt()).toByte()
        }
        return inflate(xored)
    }

    /**
     * Parse decrypted KRC text. Line format: `[start,duration]<off,dur,flag>text...`.
     * Offsets are relative to the line start; a word's end falls back to the next
     * word's start (or the line end) when its own duration is 0.
     */
    internal fun parseKrcText(text: String): Parsed {
        val lineRe = Regex("""^\[(\d+),(\d+)](.*)$""")
        val wordRe = Regex("""<(\d+),(\d+),(\d+)>([^<]*)""")
        val lines = ArrayList<LyricLine>()
        for (rawLine in text.replace("\r\n", "\n").split('\n')) {
            val line = rawLine.trim()
            if (!line.startsWith("[")) continue
            val m = lineRe.find(line) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val lineDur = m.groupValues[2].toLongOrNull() ?: 0L
            val lineEnd = lineStart + lineDur
            val content = m.groupValues[3]
            val offsets = wordRe.findAll(content).map { wm ->
                Triple(
                    wm.groupValues[1].toLongOrNull() ?: 0L,
                    wm.groupValues[2].toLongOrNull() ?: 0L,
                    wm.groupValues[4],
                )
            }.toList()
            val words = ArrayList<LyricWord>()
            for (index in offsets.indices) {
                val (offset, dur, wordText) = offsets[index]
                val start = lineStart + offset
                val end = if (dur > 0L) {
                    start + dur
                } else if (index < offsets.size - 1) {
                    lineStart + offsets[index + 1].first
                } else {
                    lineEnd
                }
                words += LyricWord(start, end, wordText)
            }
            if (words.isEmpty() && content.isNotBlank()) {
                words += LyricWord(lineStart, lineEnd, content.trim())
            }
            if (words.isEmpty()) continue
            val joined = words.joinToString("") { it.text }
            lines += LyricLine(lineStart, joined, words, lineEnd)
        }
        return Parsed(lines.sortedBy { it.timeMs })
    }

    /**
     * Parse Netease YRC text. Line format: `[start,duration](start,dur,flag)text...`.
     * Netease hands this back in the `yrc` (or `klyric`) field of the lyric endpoint.
     */
    fun parseYrc(text: String): Parsed {
        if (text.isBlank()) return Parsed(emptyList())
        val lineRe = Regex("""^\[(\d+),(\d+)](.*)$""")
        val wordRe = Regex("""\((\d+),(\d+),\d+\)([^()]*)""")
        val lines = ArrayList<LyricLine>()
        for (rawLine in text.replace("\r\n", "\n").split('\n')) {
            val line = rawLine.trim()
            if (!line.startsWith("[")) continue
            val m = lineRe.find(line) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val lineDur = m.groupValues[2].toLongOrNull() ?: 0L
            val lineEnd = lineStart + lineDur
            val content = m.groupValues[3]
            val words = wordRe.findAll(content).map { wm ->
                val start = wm.groupValues[1].toLongOrNull() ?: 0L
                val dur = wm.groupValues[2].toLongOrNull() ?: 0L
                LyricWord(start, start + dur, wm.groupValues[3])
            }.toList()
            if (words.isEmpty()) continue
            val joined = words.joinToString("") { it.text }
            lines += LyricLine(lineStart, joined, words.sortedBy { it.startMs }, lineEnd)
        }
        return Parsed(lines.sortedBy { it.timeMs })
    }

    /**
     * Serialize lines into enhanced (word-level) LRC for embedding / `.lrc` files:
     * `[mm:ss.xx]<mm:ss.xx,mm:ss.xx>字<...>词`. Players that understand enhanced LRC
     * render karaoke word highlighting; others fall back to the line text.
     */
    fun toEnhancedLrc(parsed: Parsed, withTranslation: Boolean = true): String? {
        if (parsed.isEmpty) return null
        return buildString {
            for (line in parsed.lines) {
                val stamp = timestamp(line.timeMs)
                if (line.words.isNotEmpty()) {
                    append(stamp)
                    for (w in line.words) {
                        append('<').append(timestampInner(w.startMs))
                        append(',')
                        append(timestampInner(w.endMs))
                        append('>').append(w.text)
                    }
                    append('\n')
                } else {
                    append(stamp).append(line.text).append('\n')
                }
            }
            if (withTranslation) {
                for (line in parsed.translatedLines) {
                    if (line.text.isBlank()) continue
                    append(timestamp(line.timeMs)).append(line.text).append('\n')
                }
            }
        }.trimEnd().ifEmpty { null }
    }

    /** Formats a timestamp as `[mm:ss.xx]` (centisecond precision). */
    fun timestamp(timeMs: Long): String = "[${timestampInner(timeMs)}]"

    /** Formats a timestamp as `mm:ss.xx` without brackets. */
    private fun timestampInner(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val totalSeconds = safe / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val centis = (safe % 1000) / 10
        return "%02d:%02d.%02d".format(minutes, seconds, centis)
    }

    // ---- local codec helpers (avoid Android-only Base64 /javax) ----

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun base64Decode(input: String): ByteArray? {
        val values = IntArray(256) { -1 }
        for (i in ALPHABET.indices) values[ALPHABET[i].code] = i
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in input) {
            if (c == '=' || c == '\n' || c == '\r' || c == ' ') continue
            val v = if (c.code < 256) values[c.code] else -1
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun inflate(data: ByteArray): String = try {
        InflaterInputStream(ByteArrayInputStream(data)).use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var n: Int
            while (stream.read(buf).also { n = it } > 0) out.write(buf, 0, n)
            String(out.toByteArray(), Charsets.UTF_8)
        }
    } catch (_: Exception) {
        // Some KRC payloads are raw deflate (no zlib header).
        val inflater = Inflater(true)
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) break
                out.write(buf, 0, n)
            }
            String(out.toByteArray(), Charsets.UTF_8)
        } finally {
            inflater.end()
        }
    }
}
