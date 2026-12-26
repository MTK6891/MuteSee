package com.mutesee.core.ocr

import org.junit.Assert.*
import org.junit.Test

/** Previously captured post-merge lines + reconstructed alternatives from the reference images. */
class ScreenshotRegressionTest {
    private fun load(name: String) = CorpusReplayTest().load(name)
    private fun block(text: String, y: Int, x: Int = 274, height: Int = 52) =
        OcrBlock(text, x.toFloat(), y.toFloat(), x + text.length * 30f, (y + height).toFloat())

    @Test fun spotifyDamagedTitleCanBeRecoveredFromCropWithoutChangingTheArtist() {
        val image = load("w24_liked_songs")
        val damaged = image.blocks.single { "Not That" in it.text }
        assertEquals(listOf(damaged), image.blocks.filter { OcrRows.needsRetry(it, image.blocks) })
        assertEquals(damaged, OcrRows.recoveredTitle(damaged, emptyList()))
        val crop = listOf(block("沒有什麼不同", 0))
        assertEquals(damaged, OcrRows.recoveredTitle(damaged, crop + crop))
        val fixed = OcrRows.recoveredTitle(damaged, crop)
        val tracks = TrackParser.parse(image.copy(blocks = image.blocks.map { if (it == damaged) fixed else it })).tracks
        assertEquals(12, tracks.size)
        assertEquals("沒有什麼不同", tracks.single { it.artist == "曲婉婷" }.title)
        assertEquals("酔いどれ知らず", tracks.single { it.artist == "Kanaria" }.title)
        assertFalse(tracks.any { it.title in listOf("Liked Songs", "特別的人", "Love Song") })
    }

    @Test fun keepGoodBaseWhenAlternativeLosesLettersOrArtist() {
        fun pick(base: String, other: String, ko: Boolean = true): String {
            val candidate = listOf(block(other, 40))
            return OcrRows.mergeLanguages(listOf(block(base, 40).copy(confidence = 0.85f)),
                if (!ko) candidate else emptyList(), if (ko) candidate else emptyList()).single().text
        }
        val title = "沒有什麼不同 (Not That Differe..."
        assertEquals(title, pick(title, "사2주히 (Not That Difere."))
        assertEquals("Runaway Baby", pick("Runaway Baby", "スunaway Baby", false))
        assertEquals("SQ 陶喆 - I'm OK", pick("SQ 陶喆 - I'm OK", "Sa - I'm OK"))
        assertEquals("사랑을 했다 (LOVE SCENARIO)", pick("乱码", "사랑을 했다 (LOVE SCENARIO)"))
        assertEquals("バカみたいに", pick("不明文字", "バカみたいに", false))
        assertEquals("月光 (Live in Bei...", OcrRows.searchTitle("月光 (Live in Bei..."))
        assertEquals("月光 (Moon Light)", OcrRows.searchTitle("月光 (Moon Light)"))
    }

    @Test fun artistGapHasGeometryAndRequiresAClearReading() {
        val image = load("w24_dark_songs")
        val missing = image.blocks.filter { OcrRows.missingCredit(it) != null }
        assertEquals(2, missing.size)
        for (line in missing) {
            val gap = requireNotNull(OcrRows.missingCredit(line))
            assertTrue(gap.left in 318f..346f && gap.right in 439f..449f)
            assertEquals(line, OcrRows.recoveredCredit(line, emptyList()))
            assertEquals(line, OcrRows.recoveredCredit(line, listOf(block("陶喆", 0).copy(confidence = 0.3f))))
        }
        val updated = image.blocks.map { if (it in missing) OcrRows.recoveredCredit(it, listOf(block("陶喆", 0))) else it }
        val parsed = TrackParser.parse(image.copy(blocks = updated))
        assertEquals(listOf("天天", "普通朋友"), parsed.tracks.filter { it.artist == "陶喆" }.map { it.title })
    }

    @Test fun cropReaderTrailingPunctuationDoesNotDropRecoveredName() {
        // A zoomed crop often appends a comma/dash/ellipsis beside the name. The leading
        // CJK run is the artist; trailing OCR artifacts must not invalidate a clear reading.
        fun rebuilt(text: String) = OcrBlock("Sa - I'm OK", 0f, 0f, 400f, 40f).let { line ->
            OcrRows.recoveredCredit(line, listOf(block(text, 0).copy(confidence = 0.9f)))
        }
        assertEquals("陶喆 - I'm OK", rebuilt("陶喆,").text)
        assertEquals("陶喆 - I'm OK", rebuilt("陶喆-").text)
        assertEquals("陶喆 - I'm OK", rebuilt("陶喆 …").text)
        // A zoomed crop of a few glyphs scores low; a pure Han name stays acceptable.
        fun atConf(text: String, c: Float) = OcrBlock("Sa - I'm OK", 0f, 0f, 400f, 40f).let { line ->
            OcrRows.recoveredCredit(line, listOf(block(text, 0).copy(confidence = c)))
        }
        assertEquals("陶喆 - I'm OK", atConf("陶喆,", 0.55f).text)
        assertEquals("陶喆 - I'm OK", atConf("陶喆-", 0.68f).text)
        // Genuine non-Han readings and near-guess confidence are still rejected.
        assertEquals("Sa - I'm OK", rebuilt("陶A").text)
        assertEquals("Sa - I'm OK", rebuilt("123").text)
        assertEquals("Sa - I'm OK", atConf("陶喆", 0.3f).text)
    }

    @Test fun darkAndScrollingSaltKeepNumericTitlesAndExcludePlayer() {
        val dark = TrackParser.parse(load("w24_dark_songs")).tracks
        assertEquals(10, dark.size)
        assertEquals("しゃろう", dark.single { it.title == "2:23 AM" }.artist)
        assertTrue(dark.map { it.title }.containsAll(listOf("17", "2:23 AM", "天天", "普通朋友")))
        assertFalse(dark.any { "Free Bird" in it.title || "691" in it.title })
        val long = TrackParser.parse(load("w24_long_46")).tracks
        assertEquals(46, long.size)
        assertEquals(1, long.count { it.title == "Jessfield Park" })
        assertEquals("Pictures from the Past", long.last().title)
        assertTrue(long.any { it.title == "Doom And Gloom (Jeff Bhasker Mix)" })
        assertTrue(long.any { it.title == "It Is What It Is" && it.artist == "Jamie Miller" })
        assertTrue(long.any { it.title.contains("feat. 阿尔达克") && it.artist.contains("阿尔达克") })
        assertEquals("米津玄師/宇多田ヒカル", long.single { it.title == "JANE DOE" }.artist)
        assertTrue(long.any { it.artist == "陈奕迅" })
    }

    // Synthetic text boxes measured from two dark Salt screenshots, not an ML Kit run.
    @Test fun saltHeaderWithFloatingCountAndQualityBadges() {
        val songs = listOf("我是如此相信", "半兽人", "水手怕水", "公主病", "暗号", "超跑女神", "你好吗", "退后", "疗伤烧肉粽", "迷魂曲", "Mine Mine")
        val second = listOf("バカみたいに", "兰亭序", "说了再见", "黄金甲", "烟花易冷", "雨下一整晚", "时光机", "说好的幸福呢", "给我一首歌的时间", "魔术先生")
        for ((titles, start) in listOf(songs to 317, second to 580)) {
            val blocks = mutableListOf(block("全部", 193), block("675", 400, 210, 36))
            titles.forEachIndexed { i, title ->
                val y = start + i * 252
                blocks.add(block(title, y))
                if (y > 400) blocks.add(block("HR", y + 83, 274, 28))
                val credit = if (title == second.first()) "カササギ/初音ミク - $title" else "周杰伦 - 专辑"
                blocks.add(block(credit, y + 78, 344, 42))
            }
            blocks.add(block("Free Bird", 3000, 274, 39))
            blocks.add(block("And this bird you cannot change", 3062, 274, 45))
            val tracks = TrackParser.parse(OcrResult(blocks, 1440, 3200)).tracks
            assertEquals(titles, tracks.map { it.title })
            assertEquals(titles.map { if (it == second.first()) "カササギ/初音ミク" else "周杰伦" }, tracks.map { it.artist })
        }
    }
}
