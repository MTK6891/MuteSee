package com.mutesee.core.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal object OcrRows {
    private val brokenHangul = Regex("[가-힣]\\s*[0-9]+\\s*[가-힣]")
    private val mixedInitial = Regex("^[ァ-ヺぁ-ゖ가-힣][a-z]{3,}")
    private val latinWord = Regex("^[A-Za-z]{4,}")
    private val badgeOnlyCredit = Regex("^(?:sa|s0|sq|hr|hq)\\s*[-–—]\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val alias = Regex("[（(]\\s*([A-Za-z]+(?:\\s+[A-Za-z]+)+)[. …]*$")
    private val version = Regex("\\b(?:live|mix|remix|feat|ft|version|edit|acoustic|cover|remaster\\w*|sped|slowed|instrumental)\\b", RegexOption.IGNORE_CASE)

    /** A clipped translation is a weak search term. Keep complete subtitles and edition labels. */
    fun searchTitle(text: String): String {
        val match = alias.find(text) ?: return text
        val first = text.take(match.range.first).trimEnd()
        return if (first.count(::isHan) >= 2 && !version.containsMatchIn(match.value) &&
            first.all { isHan(it) || it.isWhitespace() }) first else text
    }

    private fun losesReading(
        base: List<OcrBlock>, candidate: List<OcrBlock>, baseConf: Float, candConf: Float,
    ): Boolean {
        if (baseConf < 0.5f) return false
        val old = base.joinToString(" ") { it.text }.trim()
        val new = candidate.joinToString(" ") { it.text }.trim().trimStart('-', ' ')
        if (latinWord.containsMatchIn(old) && mixedInitial.containsMatchIn(new) &&
            old.drop(1).equals(new.drop(1), ignoreCase = true)) return true
        val han = old.count(::isHan)
        if (han < 2 || containsKana(old) || containsHangul(old)) return false
        if (brokenHangul.containsMatchIn(new) || ('\\' in new && containsHangul(new))) return true
        // An album name can mask a completely missing artist, even in a long candidate.
        if (" - " in old && old.substringBefore(" - ").count(::isHan) >= 2 &&
            badgeOnlyCredit.matches(new)) return true
        val foreign = new.count { isKana(it) || isHangul(it) }
        if (foreign == 1 && new.none(::isHan) && candConf <= baseConf) return true
        // English text after a bracket must not hide a shortened, conflicting first half.
        val prefix = new.substringBefore('(').substringBefore('（')
        return alias.containsMatchIn(new) && prefix.any(::isHangul) &&
            prefix.count(::isHangul) * 3 < han * 2 && candConf <= baseConf
    }

    /** The badge and dash survived but a gap large enough for a performer was skipped. */
    fun missingCredit(line: OcrBlock): OcrBlock? {
        if (!badgeOnlyCredit.matches(line.text)) return null
        val dash = line.symbols.indexOfFirst { it.text in listOf("-", "–", "—") }
        if (dash <= 0) return null
        val left = line.symbols[dash - 1].right
        val right = line.symbols[dash].left
        val height = (line.bottom - line.top).coerceAtLeast(1f)
        if (right - left !in height * 1.65f..height * 9f) return null
        return line.copy(left = left + height * 0.12f, right = right - height * 0.12f, symbols = emptyList())
    }

    /** Leading run of CJK characters, ignoring punctuation/artifacts the crop reader may append. */
    private fun leadingHan(text: String): String =
        text.trim().takeWhile { isHan(it) || it.isWhitespace() }.trim()

    fun recoveredCredit(line: OcrBlock, reread: List<OcrBlock>): OcrBlock {
        val album = badgeOnlyCredit.matchEntire(line.text)?.groupValues?.get(1) ?: return line
        val best = reread.singleOrNull() ?: return line
        val artist = leadingHan(best.text)
        // The crop covers only a few glyphs, so ML Kit confidence is naturally low. A pure
        // 2-8 Han name inside the measured gap is strong evidence on its own; keep a floor
        // to reject guesses (e.g. a 0.3 reading is still discarded).
        if (best.confidence < CreditRereadMinConfidence || artist.length !in 2..8 || !artist.all(::isHan)) return line
        return line.copy(text = "$artist - $album", confidence = best.confidence, symbols = emptyList())
    }

    /** Only retry a damaged mixed-script title above a nearby, aligned Han credit. */
    fun needsRetry(line: OcrBlock, blocks: List<OcrBlock>): Boolean {
        if (!alias.containsMatchIn(line.text)) return false
        val h = (line.bottom - line.top).coerceAtLeast(1f)
        val missingGlyphs = line.symbols.zipWithNext().any { (a, b) -> b.left - a.right > h * 1.25f }
        if (!brokenHangul.containsMatchIn(line.text) &&
            !(missingGlyphs && (containsKana(line.text) || containsHangul(line.text)))) return false
        return blocks.any {
            it.top - line.top in h * 0.75f..h * 2.4f && abs(it.left - line.left) < h * 1.8f &&
                it.text.count(::isHan) >= 2 && !containsHangul(it.text)
        }
    }

    fun recoveredTitle(line: OcrBlock, reread: List<OcrBlock>): OcrBlock {
        val best = reread.singleOrNull { it.confidence >= 0.60f && it.text.count(::isHan) >= 3 } ?: return line
        val text = leadingHan(best.text.substringBefore('(').substringBefore('（'))
        if (text.count(::isHan) < 3 || !text.all { isHan(it) || it.isWhitespace() }) return line
        val suffix = alias.find(line.text)?.value ?: return line
        return line.copy(text = "$text $suffix", confidence = best.confidence, symbols = emptyList())
    }

    fun mergeLanguages(
        zh: List<OcrBlock>,
        ja: List<OcrBlock>,
        ko: List<OcrBlock>,
    ): List<OcrBlock> {
        var rows = groupRows(zh)
        if (ko.isNotEmpty()) {
            rows = mergeRows(rows, groupRows(ko), korean = true) { row -> row.any { containsHangul(it.text) } }
        }
        if (ja.isNotEmpty()) {
            rows = mergeRows(rows, groupRows(ja), korean = false) { row -> row.any { containsKana(it.text) } }
        }
        return rows.flatten().sortedWith(compareBy({ (it.top + it.bottom) / 2f }, { it.left }))
    }

    private fun rowConfidence(row: List<OcrBlock>): Float =
        if (row.isEmpty()) 0f else row.sumOf { it.confidence.toDouble() }.toFloat() / row.size

    /**
     * A candidate that is much shorter than the base row (e.g. only the track number of a
     * "title + number" line) would drop the rest of the line, so it must not replace it.
     */
    private fun substantial(base: List<OcrBlock>, candidate: List<OcrBlock>): Boolean {
        val baseLen = base.sumOf { it.text.length }
        val candLen = candidate.sumOf { it.text.length }
        return baseLen == 0 || candLen >= baseLen * 0.5f
    }

    // Score only after checking script and text coverage. Scores can be missing or tied.
    private fun mergeRows(
        base: List<List<OcrBlock>>,
        other: List<List<OcrBlock>>,
        korean: Boolean,
        appendUnmatched: (List<OcrBlock>) -> Boolean,
    ): List<List<OcrBlock>> {
        if (other.isEmpty()) return base
        val used = BooleanArray(other.size)
        val out = ArrayList<List<OcrBlock>>(base.size + other.size)
        for (row in base) {
            val index = other.indices.filter { !used[it] && sameRow(row, other[it]) }
                .minByOrNull { abs(rowCenter(other[it]) - rowCenter(row)) }
            if (index != null) {
                used[index] = true
                val candidate = other[index]
                val baseConf = rowConfidence(row)
                val candConf = rowConfidence(candidate)
                val baseHasKana = row.any { containsKana(it.text) }
                val baseHasHangul = row.any { containsHangul(it.text) }
                val candHasKana = candidate.any { containsKana(it.text) }
                val candHasHangul = candidate.any { containsHangul(it.text) }
                val candHangul = candidate.sumOf { block -> block.text.count { isHangul(it) } }
                val baseKana = row.sumOf { block -> block.text.count { isKana(it) } }
                val baseHangul = row.sumOf { block -> block.text.count { isHangul(it) } }
                val candKana = candidate.sumOf { block -> block.text.count { isKana(it) } }
                val better = when {
                    !substantial(row, candidate) -> false
                    losesReading(row, candidate, baseConf, candConf) -> false
                    korean -> when {
                        baseHasHangul && !candHasHangul -> false
                        baseKana >= 3 && candConf < baseConf + 0.1f -> false
                        candHangul >= 3 && candConf >= KoreanRowMinConfidence -> true
                        candHangul >= 2 && candConf >= 0.55f && candConf >= baseConf - 0.05f -> true
                        else -> candConf > baseConf + ConfidenceMargin
                    }
                    else -> when {
                        baseHangul >= 2 && candKana < 3 -> false
                        candHasKana && !baseHasKana -> candConf >= KanaMinConfidence
                        else -> candConf > baseConf + ConfidenceMargin
                    }
                }
                out.add(if (better) candidate else row)
            } else {
                out.add(row)
            }
        }
        for (i in other.indices) {
            if (!used[i] && appendUnmatched(other[i]) && rowConfidence(other[i]) >= AppendMinConfidence) {
                out.add(other[i])
            }
        }
        return out
    }

    private fun isHan(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3400..0x9FFF || c in 0xF900..0xFAFF
    }

    private fun groupRows(blocks: List<OcrBlock>): List<List<OcrBlock>> {
        if (blocks.isEmpty()) return emptyList()
        val heights = blocks.map { (it.bottom - it.top).coerceAtLeast(1f) }.sorted()
        val threshold = heights[heights.size / 2] * 0.5f
        val sorted = blocks.sortedBy { (it.top + it.bottom) / 2f }
        val rows = ArrayList<MutableList<OcrBlock>>()
        var center = 0f
        var sum = 0f
        var count = 0
        for (block in sorted) {
            val c = (block.top + block.bottom) / 2f
            if (rows.isEmpty() || abs(c - center) > threshold) {
                rows.add(mutableListOf(block))
                center = c
                sum = c
                count = 1
            } else {
                rows.last().add(block)
                sum += c
                count++
                center = sum / count
            }
        }
        return rows
    }

    private fun rowCenter(row: List<OcrBlock>): Float =
        (row.minOf { it.top } + row.maxOf { it.bottom }) / 2f

    private fun sameRow(a: List<OcrBlock>, b: List<OcrBlock>): Boolean {
        val aTop = a.minOf { it.top }
        val aBottom = a.maxOf { it.bottom }
        val bTop = b.minOf { it.top }
        val bBottom = b.maxOf { it.bottom }
        val aHeight = (aBottom - aTop).coerceAtLeast(1f)
        val bHeight = (bBottom - bTop).coerceAtLeast(1f)
        val overlap = min(aBottom, bBottom) - max(aTop, bTop)
        if (overlap < min(aHeight, bHeight) * 0.35f) return false
        if (abs(rowCenter(a) - rowCenter(b)) > max(aHeight, bHeight) * 0.8f) return false
        // Horizontally the two rows must overlap (or be nearly on top of each other), so a
        // track number on the far left never steals the artist line of the same song.
        val aLeft = a.minOf { it.left }
        val aRight = a.maxOf { it.right }
        val bLeft = b.minOf { it.left }
        val bRight = b.maxOf { it.right }
        val overlapX = min(aRight, bRight) - max(aLeft, bLeft)
        val minWidth = min(aRight - aLeft, bRight - bLeft).coerceAtLeast(1f)
        val centerXDiff = abs((aLeft + aRight) / 2f - (bLeft + bRight) / 2f)
        return overlapX >= minWidth * 0.25f || centerXDiff <= minWidth * 0.75f + 8f
    }

    private fun isKana(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3041..0x3096 || c in 0x309D..0x309F ||
            c in 0x30A1..0x30FA || c == 0x30FC ||
            c in 0x31F0..0x31FF || c in 0xFF66..0xFF9D
    }

    private fun containsKana(text: String): Boolean = text.any { isKana(it) }

    private fun isHangul(ch: Char): Boolean {
        val c = ch.code
        return c in 0xAC00..0xD7A3 || c in 0x1100..0x11FF || c in 0x3130..0x318F
    }

    private fun containsHangul(text: String): Boolean = text.any { isHangul(it) }

    private const val ConfidenceMargin = 0.04f
    private const val AppendMinConfidence = 0.5f
    private const val KanaMinConfidence = 0.45f
    private const val KoreanRowMinConfidence = 0.45f
    private const val CreditRereadMinConfidence = 0.45f
}
