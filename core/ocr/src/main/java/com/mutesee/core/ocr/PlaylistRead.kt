package com.mutesee.core.ocr

import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs

internal object PlaylistRead {
    private val hanGap = Regex("(?<=[一-鿿ぁ-ヿ])\\s+(?=[一-鿿ぁ-ヿ])")
    private fun Ink.block(r: LineReader.Result) = OcrBlock(r.text, left.toFloat(), top.toFloat(),
        right.toFloat(), bottom.toFloat(), r.confidence)

    /** Reject generic settings and message lists without a repeated music-specific layout. */
    fun supported(src: PixelSource, rows: List<PlaylistLayout.Row>, credits: List<Ink>): Boolean {
        if (rows.size !in 4..100) return false
        var art = 0
        var control = 0
        val strip = IntArray(src.width)
        for ((index, row) in rows.withIndex()) {
            val x = row.title.last().left
            src.get(0, (row.title.last().center + row.credit.center) / 2, src.width, 1, strip)
            var jumps = 0
            for (i in src.width / 25 until x - src.width / 36) {
                if (abs((strip[i] and 255) - (strip[i-1] and 255)) > 12) jumps++
            }
            if (jumps > 4) art++
            val featured = (src.width*79/100 until src.width*91/100).count {
                val c = strip[it]
                (c ushr 8 and 255) > (c ushr 16 and 255) + 60
            }
            if (featured > src.width / 80 || credits[index].left > row.credit.left + src.width / 48) control++
        }
        return art * 4 >= rows.size && control * 2 >= rows.size
    }

    fun scan(src: PixelSource, rows: List<PlaylistLayout.Row>, credits: List<Ink>, reader: LineReader, checkActive: () -> Unit): OcrResult? {
        val found = ArrayList<OcrBlock>(rows.size * 2)
        val normalLeft = credits.map { it.left }.sorted()[credits.size / 2]
        val normalHeight = credits.map { it.height }.sorted()[credits.size / 2]
        var weak = 0
        var retries = 0
        val repeated = LinkedHashMap<Ink, LineReader.Result>()
        for ((i, row) in rows.withIndex()) {
            checkActive()
            val parts = row.title.map { reader.read(src, it) }
            val title = LineReader.Result(hanGap.replace(parts.joinToString(" ") { it.text }, ""),
                parts.minOf { it.confidence })
            if (i == 0 && row.title.first().top < src.width*.2f &&
                (title.text.startsWith("歌曲") || title.text.startsWith("全部"))) continue
            var box = credits[i]
            // A faint badge may blend into the surface. Other credit rows establish the gutter.
            if (normalLeft - box.left > src.width*.025f && box.left == row.credit.left &&
                box.right - normalLeft > normalHeight && box.left < normalLeft &&
                credits.count { abs(it.left-normalLeft) < src.width*.012f } >= rows.size*.65f) {
                box = box.copy(left=normalLeft)
            }
            val clipped = box.height < normalHeight*.81f
            if (clipped && i == rows.lastIndex && box.bottom + normalHeight < src.height)
                box = box.copy(bottom=box.top + normalHeight)
            checkActive()
            val clippedMatch = if (clipped && i == rows.lastIndex) (0 until i).firstOrNull { j ->
                val previous = rows[j].credit
                val commonLeft = max(normalLeft, previous.left)
                val end = min(previous.right, row.credit.right)
                val height = row.credit.height
                credits[j] in repeated && abs(previous.right-row.credit.right) < normalHeight/2 &&
                    end - commonLeft > normalHeight * 3 &&
                    sameInk(src, previous.copy(left=commonLeft,right=end),
                        box.copy(left=commonLeft,right=end), height)
            } else null
            if (clippedMatch != null) box = box.copy(right=credits[clippedMatch].right)
            val artist = clippedMatch?.let { repeated[credits[it]] } ?: repeated.entries.firstOrNull { (prior, _) ->
                // Reuse only if the visible artist pixels match. Never infer a singer from nearby names.
                sameInk(src, prior, box, if (clipped) row.credit.height else box.height)
            }?.value ?: run {
                var text = reader.read(src, box, pad = if (box.lightText) .22f else .10f,
                    stretch = if (box.lightText) 1.4f else 3.1f)
                // Strong contrast on pale captions can erase the fine strokes of CJK names.
                // Try the unmodified pixels only on ambiguous, short, complete names.
                if (!box.lightText && !clipped && text.confidence < .94f && retries < 4 &&
                    text.text.length in 2..8 && text.text.all { it in '一'..'鿿' }) {
                    checkActive()
                    retries++
                    val alt = reader.read(src, box)
                    if (alt.confidence > text.confidence + .03f && alt.text.length == text.text.length &&
                        alt.text.all { it in '一'..'鿿' } &&
                        alt.text.indices.count { alt.text[it] != text.text[it] } <= 1) text = alt
                }
                if (text.confidence > .90f && !clipped && repeated.size < 24) repeated[box] = text
                text
            }
            if (title.confidence < .78f || artist.confidence < .62f || artist.text.isBlank()) weak++
            if (title.text.isBlank() || title.confidence < .50f || weak > max(1, rows.size / 5)) return null
            found.add(row.title.last().block(title))
            found.add(box.block(artist))
        }
        return OcrResult(found,src.width,src.height)
    }

    private fun sameInk(src: PixelSource, a: Ink, b: Ink, visible: Int): Boolean {
        if (abs(a.left-b.left)>3 || abs(a.width-b.width)>4 || abs(a.height-b.height)>3 ||
            a.lightText != b.lightText || visible < a.height*.67f) return false
        val w = min(a.width,b.width)
        val h = min(visible,a.height) - if (visible < b.height) max(3, a.height/8) else 2
        if (h < 12 || w > 500) return false
        val p = IntArray(w*h)
        val q = IntArray(w*h)
        val x = min(a.left, b.left)
        src.get(x,a.top,w,h,p)
        val offsets = if (visible < b.height) -1..1 else 0..0
        for (dy in offsets) {
            if (b.top+dy < 0 || b.top+dy+h > src.height) continue
            src.get(x,b.top+dy,w,h,q)
            var diff = 0
            for (k in p.indices step 2) {
                diff += abs((p[k] ushr 8 and 255) - (q[k] ushr 8 and 255))
                if (diff > w*h*3) break
            }
            if (diff <= w*h*3) return true
        }
        return false
    }

    /** Locate a colored rectangular quality mark and a centered dash between two spaces. */
    fun artistBox(src: PixelSource, line: Ink): Ink {
        val h = line.height
        val w = line.width
        val rgba = IntArray(h*w)
        src.get(line.left, line.top, w, h, rgba)
        val hi = IntArray(w) { -1 }
        val lo = IntArray(w) { h }
        val colored = IntArray(w)
        for (x in 0 until w) for (y in 0 until h) {
            val c = rgba[w*y+x]
            val r = c ushr 16 and 255
            val g = c ushr 8 and 255
            val b = c and 255
            if (maxOf(r,g,b) - minOf(r,g,b) > 43) colored[x]++
            val luma = (r*77 + g*150 + b*29) shr 8
            if (if (line.lightText) luma > 87 else luma < 192) {
                hi[x] = y
                if (y < lo[x]) lo[x] = y
            }
        }
        val mark = min(w, src.width*55/1000)
        val badge = (0 until mark).count { colored[it] >= h*.30f } >= src.width*.018f
        var left = 0
        if (badge) {
            val edge = (0 until mark).lastOrNull { colored[it] >= h*.28f } ?: 0
            val next = (edge+1 until w).firstOrNull { hi[it] >= 0 }
            if (next != null && next-edge > h*.12f) left = next
        }
        var right = w
        var x = left
        while (x < w) {
            val space = x
            while (x < w && hi[x] < 0) x++
            val start = x
            var bottom = -1
            var top = h
            while (x < w && hi[x] >= 0) {
                top = min(top,lo[x])
                bottom = max(bottom,hi[x])
                x++
            }
            if (start - space < h*.19f || space-left < h*.45f || x >= w) continue
            if (x-start < h*.21f || x-start > h*.94f || bottom-top > h*.23f ||
                top < h*.22f || bottom > h*.79f) continue
            var next = x
            while (next < w && hi[next] < 0) next++
            if (next - x >= h*.18f && next < w) { right = space; break }
        }
        return if (right-left > h*.4f) line.copy(left=line.left+left, right=line.left+right) else line
    }
}
