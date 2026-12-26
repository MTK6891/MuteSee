package com.mutesee.core.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** ARGB reader. Request only a strip or a single line, never a copy of a long screenshot. */
internal interface PixelSource {
    val width: Int
    val height: Int
    fun get(x: Int, y: Int, w: Int, h: Int, dest: IntArray)
}

internal data class Ink(val left: Int, val top: Int, val right: Int, val bottom: Int, val lightText: Boolean) {
    val height get() = bottom - top
    val width get() = right - left
    val center get() = (top + bottom) / 2
}

internal object PlaylistLayout {
    private fun luma(c: Int) = ((c ushr 16 and 255) * 77 + (c ushr 8 and 255) * 150 + (c and 255) * 29) shr 8

    /** Estimate the local surface from the modal brightness, ignoring covers and action buttons. */
    fun lines(src: PixelSource, narrow: Boolean = false): List<Ink> {
        val w = src.width
        if (w < 400 || src.height < w || w > 2500) return emptyList()
        val x0 = w * (if (narrow) 239 else 185) / 1000
        val n = w * 78 / 100 - x0
        val buf = IntArray(n * 64)
        val bins = IntArray(16)
        val out = ArrayList<Ink>()
        var top = -1
        var last = 0
        var left = n
        var right = 0
        var dark = false
        fun finish() {
            if (top >= 0 && last + 1 - top in w / 76..w / 13 && right - left > w / 75) {
                out.add(Ink(left + x0, top, right + x0 + 1, last + 1, dark))
            }
            top = -1
            left = n
            right = 0
        }
        val limit = if (narrow) min(w / 2, src.height) else src.height
        for (start in 0 until limit step 64) {
            val h = min(64, limit - start)
            src.get(x0, start, n, h, buf)
            bins.fill(0)
            for (i in 0 until n * h step 11) bins[luma(buf[i]) shr 4]++
            var mode = 0
            for (i in 1..15) if (bins[i] > bins[mode]) mode = i
            val background = mode * 16 + 8
            for (j in 0 until h) {
                val y = start + j
                var first = n
                var end = -1
                var count = 0
                val base = j * n
                for (i in 0 until n step 2) {
                    val diff = luma(buf[base + i]) - background
                    if ((if (background < 128) diff else -diff) > 54) {
                        if (first == n) first = i
                        end = i
                        count++
                    }
                }
                if (count >= max(2, w / 430)) {
                    if (top < 0) { top = y; dark = background < 128 }
                    left = min(left, first)
                    right = max(right, end)
                    last = y
                } else if (top >= 0 && y - last > max(1, w / 440)) finish()
            }
        }
        finish()
        return out
    }

    data class Row(val title: List<Ink>, val credit: Ink)

    fun rows(src: PixelSource): List<Row> {
        val width = src.width
        val bands = lines(src)
        if (bands.size < 8) return emptyList()
        val groups = ArrayList<Row>()
        val recent = ArrayList<Ink>()
        for (band in bands) {
            if (band.left > width * 0.33f || band.top < width * 0.10f) continue
            val prev = recent.lastOrNull()
            if (prev != null && (band.center - prev.center).toFloat() !in width * .026f..width * .076f) recent.clear()
            if (recent.isNotEmpty() && band.height <= recent.last().height * 1.17f) {
                groups.add(Row(recent.takeLast(2), band))
            }
            recent.add(band)
        }
        if (groups.size < 4) return emptyList()
        // The final line of each 2- or 3-line cluster is the credit.
        val candidates = groups.filterIndexed { i, g ->
            i == groups.lastIndex || groups[i+1].credit.center - g.credit.center > width * .09f
        }
        if (candidates.size < 4) return emptyList()
        val pitches = candidates.zipWithNext { a, b -> b.credit.center - a.credit.center }.sorted()
        val pitch = pitches[pitches.size / 2]
        if (pitch.toFloat() !in width * 0.11f..width * 0.27f) return emptyList()
        val anchor = candidates.map { it.title.last().left }.sorted()[candidates.size / 2]
        val regular = candidates.mapNotNull { g ->
            val t = g.title.takeLastWhile { abs(it.left-anchor) < width * .035f && it.width > width * .023f }
            if (t.isEmpty() || g.credit.center > src.height - width * .10f ||
                g.credit.lightText != t.last().lightText) null else Row(t,g.credit)
        }.toMutableList()
        if (regular.size < 4 || regular.zipWithNext().count { (a,b) ->
                abs(b.credit.center - a.credit.center - pitch) < pitch * .23f
            } < (regular.size - 1) * .75f) return emptyList()
        // A floating shuffle control can obscure only the left edge of the top row.
        val first = regular.first()
        val expected = first.credit.center - pitch
        if (expected.toFloat() in width * .20f..width * .43f) {
            val narrow = lines(src, true)
            val offset = first.credit.center - first.title.last().center
            val a = narrow.singleOrNull { abs(it.center - expected + offset) < pitch * .07f }
            val b = narrow.singleOrNull { abs(it.center - expected) < pitch * .07f }
            if (a != null && b != null && a.width > width * .045f && b.width > width * .04f) {
                regular.add(0, Row(listOf(a.copy(left = anchor)), b))
            }
        }
        if (regular.zipWithNext().any { (a,b) -> b.credit.center - a.credit.center > pitch * 1.55f }) return emptyList()
        return regular
    }
}
