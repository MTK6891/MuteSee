package com.mutesee.core.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackParserTest {
    @Test
    fun albumWithoutSpacesDoesNotBecomePartOfSinger() {
        val tracks = parse(
            line("唯一", 100f), line("G.E.M.邓紫棋-T.LM.E.", 157f, height = 34f),
            line("ライトダンス", 270f), line("サカナクション-シンシロ", 327f, height = 34f),
            line("Numb", 440f), line("Jay-Z", 497f, height = 34f),
        ).tracks
        assertEquals(listOf("G.E.M.邓紫棋", "サカナクション", "Jay-Z"), tracks.map { it.artist })
    }

    @Test
    fun commonWordsAndSingleLettersSurviveWhenPairedWithArtist() {
        val result = TrackParser.parse(listOf(
            line("播放全部", 260f, 180f),
            line("Home", 460f, 180f), line("Michael Bublé - It's Time", 520f, 180f, 34f),
            line("喜欢", 670f, 180f), line("张悬 - 亲爱的…我还不知道", 730f, 180f, 34f),
            line("X", 880f, 180f), line("Other Artist", 940f, 180f, 34f),
            line("Home", 1890f, 80f, 30f),
        ), 1080f, 1920f)
        assertEquals(listOf("Home", "喜欢", "X"), result.tracks.map { it.title })
        assertEquals(listOf("Michael Bublé", "张悬", "Other Artist"), result.tracks.map { it.artist })
    }

    @Test
    fun controlsAndOrphanedQualityCreditAreNotTracks() {
        val result = TrackParser.parse(listOf(
            line("播放全部", 200f, 180f),
            line("Hi-Res) Avicii", 410f, 180f, 35f),
            line("Shivers", 560f, 180f), line("Ed Sheeran", 620f, 180f, 35f),
            line("搜索歌单内歌曲", 780f, 180f),
            line("下载全部", 920f, 180f),
            line("晴天", 1100f, 180f), line("周杰伦", 1160f, 180f, 35f),
            line("开通VIP畅听全部歌曲", 1330f, 180f),
        ), 1080f, 1920f)
        assertEquals(listOf("Shivers", "晴天"), result.tracks.map { it.title })
    }

    @Test
    fun stripOnlyOneRowNumberAndPreserveTitleNumbers() {
        val result = parse(
            line("01. 3 AM", 160f), line("Artist One", 218f, height = 34f),
            line("02. 7 Years", 350f), line("Lukas Graham", 408f, height = 34f),
        )
        assertEquals(listOf("3 AM", "7 Years"), result.tracks.map { it.title })
    }

    private val width = 1080f

    private fun line(text: String, top: Float, left: Float = 80f, height: Float = 48f, confidence: Float = 1f) =
        OcrBlock(
            text = text,
            left = left,
            top = top,
            right = left + text.length * height * 0.6f,
            bottom = top + height,
            confidence = confidence,
        )

    private fun parse(vararg lines: OcrBlock): ParseResult =
        TrackParser.parse(lines.toList(), width)

    @Test
    fun numberedPlaylistWithDashSeparator() {
        val result = parse(
            line("1. 晴天 - 周杰伦", 100f),
            line("2. 稻香 - 周杰伦", 180f),
            line("3. 海阔天空 - Beyond", 260f),
        )
        assertEquals(3, result.tracks.size)
        assertEquals("晴天", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
        assertEquals("海阔天空", result.tracks[2].title)
        assertEquals("Beyond", result.tracks[2].artist)
        assertFalse(result.lowConfidence)
    }

    @Test
    fun chineseNumberingAndFullWidthSeparator() {
        val result = parse(
            line("一、夜曲｜周杰伦", 100f),
            line("二、枫｜周杰伦", 180f),
        )
        assertEquals(listOf("夜曲", "枫"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun twoLineEntriesMergeSmallerArtistLine() {
        val result = parse(
            line("晴天", 100f, height = 56f),
            line("周杰伦 · 叶惠美", 162f, left = 86f, height = 36f),
            line("稻香", 240f, height = 56f),
            line("周杰伦 · 魔杰座", 302f, left = 86f, height = 36f),
        )
        assertEquals(2, result.tracks.size)
        assertEquals("周杰伦", result.tracks[0].artist)
        assertEquals("叶惠美", result.tracks[0].album)
        assertEquals("魔杰座", result.tracks[1].album)
    }

    @Test
    fun dotArtistLineMergesEvenWithSameHeight() {
        val result = parse(
            line("夜曲", 100f),
            line("周杰伦 · 十一月的萧邦", 160f, left = 90f),
            line("枫", 230f),
        )
        assertEquals(2, result.tracks.size)
        assertEquals("夜曲", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
        assertEquals("枫", result.tracks[1].title)
        assertTrue(result.tracks[1].artist.isEmpty())
    }

    @Test
    fun noiseLinesAreDropped() {
        val result = parse(
            line("歌单", 20f),
            line("播放全部", 70f),
            line("1", 120f),
            line("03:45", 170f),
            line("128万播放", 220f),
            line("晴天 - 周杰伦", 280f),
            line("评论", 350f),
            line("VIP", 390f),
            line("共 1 首", 440f),
        )
        assertEquals(1, result.tracks.size)
        assertEquals("晴天", result.tracks[0].title)
    }

    @Test
    fun playlistHeaderStatsWithLeadingBarAreDropped() {
        val result = parse(
            line("我喜欢的音乐", 40f),
            line("|共7首·320次播放", 90f),
            line("1. 晴天", 140f),
            line("周杰伦", 145f, left = 520f),
            line("2. 稻香", 220f),
            line("周杰伦", 225f, left = 520f),
            line("|3. 枫", 300f),
            line("周杰伦", 305f, left = 520f),
        )
        assertEquals(listOf("晴天", "稻香", "枫"), result.tracks.map { it.title })
    }

    @Test
    fun blocksOnSameVisualLineAreJoined() {
        val result = parse(
            line("1. 晴天", 100f, left = 80f, height = 48f),
            line("周杰伦", 102f, left = 520f, height = 44f),
            line("2. 稻香", 180f, left = 80f, height = 48f),
            line("周杰伦", 182f, left = 520f, height = 44f),
        )
        assertEquals(2, result.tracks.size)
        assertEquals("晴天", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
    }

    @Test
    fun dashInsideBracketsIsNotASeparator() {
        val result = parse(
            line("1. 晴天 (Live - 2019) - 周杰伦", 100f),
            line("2. 稻香 - 周杰伦", 180f),
        )
        assertEquals("晴天 (Live - 2019)", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
    }

    @Test
    fun duplicateTracksAreRemoved() {
        val result = parse(
            line("晴天 - 周杰伦", 100f),
            line("1. 晴天 - 周杰伦", 180f),
            line("晴天 -  周杰伦", 260f),
        )
        assertEquals(1, result.tracks.size)
    }

    @Test
    fun outOfOrderBoxesAreSortedByVerticalPosition() {
        val result = parse(
            line("稻香 - 周杰伦", 260f),
            line("晴天 - 周杰伦", 100f),
            line("七里香 - 周杰伦", 180f),
        )
        assertEquals(listOf("晴天", "七里香", "稻香"), result.tracks.map { it.title })
    }

    @Test
    fun confidenceBoostsAndClampsToOne() {
        val result = parse(line("晴天 - 周杰伦", 100f, confidence = 0.6f))
        assertEquals(0.8f, result.tracks[0].confidence, 0.001f)
        val high = parse(line("晴天 - 周杰伦", 100f, confidence = 1f))
        assertEquals(1f, high.tracks[0].confidence, 0.001f)
    }

    @Test
    fun singleTrackWithoutSeparatorIsLowConfidence() {
        val result = parse(line("晴天", 100f))
        assertEquals(1, result.tracks.size)
        assertTrue(result.lowConfidence)
    }

    @Test
    fun singleTrackWithSeparatorIsConfident() {
        val result = parse(line("晴天 - 周杰伦", 100f))
        assertFalse(result.lowConfidence)
    }

    @Test
    fun lyricTextStillReturnsEditableTracks() {
        val result = parse(
            line("故事的小黄花", 100f),
            line("从出生那年就飘着", 160f),
        )
        assertTrue(result.tracks.isNotEmpty())
        val single = parse(line("故事的小黄花", 100f))
        assertTrue(single.lowConfidence)
    }

    @Test
    fun emptyBlocksYieldNoTracks() {
        val result = TrackParser.parse(emptyList(), width)
        assertTrue(result.tracks.isEmpty())
        assertTrue(result.lowConfidence)
    }

    @Test
    fun trackCountIsCappedAtHundred() {
        val lines = (1..140).map { line("$it. 歌曲$it - 歌手$it", 100f + it * 60f) }
        val result = parse(*lines.toTypedArray())
        assertEquals(100, result.tracks.size)
    }

    @Test
    fun fullWidthPipeAndSpacedPipeSplitArtist() {
        val result = parse(
            line("1. 夜曲 | 周杰伦", 100f),
            line("2. 枫 ｜ 周杰伦", 180f),
        )
        assertEquals(listOf("夜曲", "枫"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun artistWithDotSplitsAlbumFromMainLine() {
        val result = parse(line("晴天 - 周杰伦 · 叶惠美", 100f))
        assertEquals("周杰伦", result.tracks[0].artist)
        assertEquals("叶惠美", result.tracks[0].album)
    }

    @Test
    fun enDashAndEmDashSeparators() {
        val result = parse(
            line("晴天 – 周杰伦", 100f),
            line("稻香 — 周杰伦", 180f),
        )
        assertEquals(listOf("晴天", "稻香"), result.tracks.map { it.title })
    }

    @Test
    fun standaloneArtistLineDoesNotBecomeTrack() {
        val result = parse(
            line("晴天 - 周杰伦", 100f, height = 48f),
            line("叶惠美", 156f, left = 85f, height = 32f),
            line("稻香 - 周杰伦", 220f, height = 48f),
        )
        assertEquals(2, result.tracks.size)
        assertEquals("叶惠美", result.tracks[0].album)
        assertEquals("稻香", result.tracks[1].title)
    }

    @Test
    fun durationOnSameRowIsIgnoredAndArtistComesFromSecondLine() {
        val result = parse(
            line("1. 晴天", 100f, left = 80f, height = 48f),
            line("04:29", 104f, left = 880f, height = 44f),
            line("周杰伦", 156f, left = 86f, height = 34f),
            line("2. 稻香", 220f, left = 80f, height = 48f),
            line("03:43", 224f, left = 880f, height = 44f),
            line("周杰伦", 276f, left = 86f, height = 34f),
        )
        assertEquals(listOf("晴天", "稻香"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun durationAfterSeparatorIsNotArtist() {
        val result = parse(
            line("1. 晴天 - 04:29", 100f),
            line("2. 稻香 - 03:43", 180f),
        )
        assertEquals(listOf("晴天", "稻香"), result.tracks.map { it.title })
        assertEquals(listOf("", ""), result.tracks.map { it.artist })
    }

    @Test
    fun artistColumnWithDurationKeepsArtist() {
        val result = parse(
            line("1. 晴天", 100f, left = 80f, height = 48f),
            line("周杰伦", 102f, left = 520f, height = 44f),
            line("04:29", 104f, left = 880f, height = 44f),
        )
        assertEquals("晴天", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
    }

    @Test
    fun tallTitleBoxDoesNotSwallowNextRow() {
        val result = parse(
            line("1. 晴天", 100f, left = 80f, height = 56f),
            line("周杰伦", 162f, left = 86f, height = 34f),
            line("2. 稻香", 240f, left = 80f, height = 44f),
            line("周杰伦", 296f, left = 86f, height = 32f),
            line("3. 夜曲", 360f, left = 80f, height = 44f),
        )
        assertEquals(listOf("晴天", "稻香", "夜曲"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦", ""), result.tracks.map { it.artist })
    }

    @Test
    fun leadingPipeOnArtistLineIsTrimmed() {
        val result = parse(
            line("3. 夜曲", 100f, left = 80f, height = 44f),
            line("|周杰伦", 156f, left = 82f, height = 32f),
        )
        assertEquals("夜曲", result.tracks[0].title)
        assertEquals("周杰伦", result.tracks[0].artist)
    }

    @Test
    fun plainTextPlaylistParsesOneLinePerSong() {
        val result = TrackParser.parseText("1. 晴天 - 周杰伦\n2. 稻香 - 周杰伦\n\n3. 海阔天空 - Beyond")
        assertEquals(listOf("晴天", "稻香", "海阔天空"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦", "Beyond"), result.tracks.map { it.artist })
        assertFalse(result.lowConfidence)
    }

    private fun box(
        text: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        symbols: List<OcrSymbol> = emptyList(),
    ) = OcrBlock(text, left, top, right, bottom, confidence = 1f, symbols = symbols)

    @Test
    fun titleWithLargerArtistBoxStillPairs() {
        val result = parse(
            box("Yellow", 200f, 255f, 329f, 286f),
            box("Coldplay", 200f, 311f, 334f, 347f),
            box("流沙", 200f, 562f, 282f, 602f),
            box("陶喆", 202f, 626f, 266f, 657f),
        )
        assertEquals(listOf("Yellow", "流沙"), result.tracks.map { it.title })
        assertEquals(listOf("Coldplay", "陶喆"), result.tracks.map { it.artist })
    }

    @Test
    fun coverArtTextMergedIntoArtistRowIsTrimmedBySymbols() {
        val result = parse(
            box("Yellow", 200f, 255f, 329f, 286f),
            box("Coldplay", 200f, 311f, 334f, 347f),
            box("愛愛愛", 194f, 874f, 323f, 918f),
            box(
                "M方大同", 41f, 934f, 299f, 992f,
                symbols = listOf(
                    OcrSymbol("M", 41f, 945f, 163f, 992f),
                    OcrSymbol("方", 161f, 938f, 246f, 982f),
                    OcrSymbol("大", 245f, 936f, 280f, 976f),
                    OcrSymbol("同", 278f, 934f, 297f, 973f),
                ),
            ),
            box(
                "浮林俊傑", 119f, 1030f, 299f, 1070f,
                symbols = listOf(
                    OcrSymbol("浮", 119f, 1030f, 169f, 1068f),
                    OcrSymbol("林", 201f, 1032f, 232f, 1070f),
                    OcrSymbol("俊", 234f, 1032f, 265f, 1070f),
                    OcrSymbol("傑", 268f, 1032f, 299f, 1070f),
                ),
            ),
        )
        assertEquals(listOf("Yellow", "愛愛愛", "林俊傑"), result.tracks.map { it.title })
        assertEquals(listOf("Coldplay", "方大同", ""), result.tracks.map { it.artist })
    }

    @Test
    fun coverArtNoiseAndStrayArtistLineAreDropped() {
        val result = parse(
            box("coLDHLAY- BARACHUTES", 71f, 246f, 144f, 256f),
            box("Yellow", 200f, 255f, 329f, 286f),
            box("Coldplay", 200f, 311f, 334f, 347f),
            box("Kanaria", 203f, 473f, 313f, 498f),
            box("流沙", 200f, 562f, 282f, 602f),
            box("陶喆", 202f, 626f, 266f, 657f),
        )
        assertEquals(listOf("Yellow", "流沙"), result.tracks.map { it.title })
        assertEquals(listOf("Coldplay", "陶喆"), result.tracks.map { it.artist })
    }

    @Test
    fun topTitleAndBottomTabsAreNotSongs() {
        val w = 1080f
        val h = 2400f
        val result = TrackParser.parse(
            listOf(
                box("Liked Songs", 422f, 141f, 657f, 183f),
                box("Yellow", 200f, 255f, 329f, 286f),
                box("Coldplay", 200f, 311f, 334f, 347f),
                box("特别的人", 180f, 2138f, 312f, 2171f),
                box("方大同", 180f, 2184f, 276f, 2216f),
                box(".ove Song", 212f, 2291f, 398f, 2346f),
                box("首页", 155f, 2345f, 205f, 2370f),
                box("搜索", 503f, 2343f, 574f, 2371f),
                box("你的媒体库", 833f, 2345f, 968f, 2370f),
            ),
            w,
            h,
        )
        assertEquals(listOf("Yellow", "特别的人"), result.tracks.map { it.title })
        assertEquals(listOf("Coldplay", "方大同"), result.tracks.map { it.artist })
    }

    @Test
    fun realPlaylistScreenshotKeepsSongsAndDropsChromeNoise() {
        val w = 1080f
        val h = 2400f
        val blocks = listOf(
            box("coLDHLAY- BARACHUTES", 71f, 246f, 144f, 256f),
            box("From", 66f, 1842f, 90f, 1850f),
            box("有諾", 109f, 596f, 146f, 616f),
            box("Myseif", 58f, 1873f, 94f, 1887f),
            box("Yellow", 200f, 255f, 329f, 286f),
            box("Coldplay", 200f, 311f, 334f, 347f),
            box("Kanaria", 203f, 473f, 313f, 498f),
            box("流沙", 200f, 562f, 282f, 602f),
            box("陶喆", 202f, 626f, 266f, 657f),
            box("Melody", 202f, 724f, 345f, 765f),
            box("陶喆", 202f, 783f, 265f, 815f),
            box(
                "M方大同", 41f, 934f, 299f, 992f,
                symbols = listOf(
                    OcrSymbol("M", 41f, 945f, 163f, 992f),
                    OcrSymbol("方", 161f, 938f, 246f, 982f),
                    OcrSymbol("大", 245f, 936f, 280f, 976f),
                    OcrSymbol("同", 278f, 934f, 297f, 973f),
                ),
            ),
            box("愛愛愛", 194f, 874f, 323f, 918f),
            box("帶我走", 198f, 1033f, 325f, 1075f),
            box("榻丞琳", 201f, 1098f, 299f, 1130f),
            box("Always Online", 200f, 1194f, 474f, 1239f),
            box(
                "浮林俊傑", 119f, 1244f, 299f, 1291f,
                symbols = listOf(
                    OcrSymbol("浮", 119f, 1245f, 169f, 1285f),
                    OcrSymbol("林", 201f, 1248f, 232f, 1288f),
                    OcrSymbol("俊", 234f, 1249f, 265f, 1289f),
                    OcrSymbol("傑", 268f, 1250f, 299f, 1290f),
                ),
            ),
            box("一格格", 202f, 1350f, 325f, 1391f),
            box("衛蘭", 185f, 1413f, 276f, 1448f),
            box("没有什么不同(NotThat Differe", 201f, 1508f, 814f, 1550f),
            box("曲婉婷", 203f, 1570f, 298f, 1602f),
            box("老伴", 201f, 1666f, 283f, 1706f),
            box("李榮浩", 201f, 1728f, 299f, 1760f),
            box("不為誰而作的歌", 201f, 1823f, 493f, 1863f),
            box("林俊傑", 201f, 1885f, 299f, 1917f),
            box("我不雞過", 202f, 1977f, 364f, 2022f),
            box("孙燕姿", 201f, 2041f, 297f, 2075f),
            box("特別的人", 180f, 2138f, 312f, 2171f),
            box("方大同", 180f, 2184f, 276f, 2216f),
            box("Liked Songs", 422f, 141f, 657f, 183f),
            box("首页", 155f, 2345f, 205f, 2370f),
            box(".ove Song", 212f, 2291f, 398f, 2346f),
            box("搜索", 503f, 2343f, 574f, 2371f),
            box("你的媒体库", 833f, 2345f, 968f, 2370f),
        )
        val result = TrackParser.parse(blocks, w, h)
        assertEquals(
            listOf(
                "Yellow", "流沙", "Melody", "愛愛愛", "帶我走", "Always Online",
                "一格格", "没有什么不同", "老伴", "不為誰而作的歌",
                "我不雞過",
            ),
            result.tracks.map { it.title },
        )
        assertEquals(
            listOf(
                "Coldplay", "陶喆", "陶喆", "方大同", "榻丞琳", "林俊傑",
                "衛蘭", "曲婉婷", "李榮浩", "林俊傑", "孙燕姿",
            ),
            result.tracks.map { it.artist },
        )
        assertTrue(result.tracks.single { it.artist == "曲婉婷" }.rawText.contains("NotThat Differe"))
    }

    @Test
    fun titlesStartingWithNumbersKeepTheNumber() {
        val result = parse(
            line("7 Years - Lukas Graham", 100f),
            line("2002 - Anne-Marie", 180f),
            line("11:11 - Taeyeon", 260f),
        )
        assertEquals(listOf("7 Years", "2002", "11:11"), result.tracks.map { it.title })
        assertEquals(listOf("Lukas Graham", "Anne-Marie", "Taeyeon"), result.tracks.map { it.artist })
    }

    @Test
    fun numberedRowsWithSpaceStillStripTheIndex() {
        val result = parse(
            line("01 晴天", 100f, height = 40f),
            line("周杰伦", 148f, left = 84f, height = 30f),
            line("02 稻香", 230f, height = 40f),
            line("周杰伦", 278f, left = 84f, height = 30f),
        )
        assertEquals(listOf("晴天", "稻香"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun titleAndArtistInDistantColumnsAreSeparated() {
        val h = 1200f
        val result = TrackParser.parse(
            listOf(
                box("晴天", 80f, 200f, 200f, 250f),
                box("周杰伦", 420f, 202f, 520f, 248f),
                box("稻香", 80f, 300f, 200f, 350f),
                box("周杰伦", 420f, 302f, 520f, 348f),
            ),
            1080f,
            h,
        )
        assertEquals(listOf("晴天", "稻香"), result.tracks.map { it.title })
        assertEquals(listOf("周杰伦", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun bottomNowPlayingBarIsNotPartOfThePlaylist() {
        val h = 1200f
        val blocks = mutableListOf<OcrBlock>()
        for (i in 0 until 5) {
            val top = 160f + i * 150f
            blocks.add(box("歌曲$i", 120f, top, 240f, top + 42f))
            blocks.add(box("歌手$i", 122f, top + 52f, 220f, top + 84f))
        }
        // Smaller mini-player row sitting at the bottom of the screen.
        blocks.add(box("正在播放的歌", 108f, 1080f, 280f, 1110f))
        blocks.add(box("歌手甲", 110f, 1118f, 220f, 1148f))
        val result = TrackParser.parse(blocks, 1080f, h)
        assertEquals((0 until 5).map { "歌曲$it" }, result.tracks.map { it.title })
    }

    @Test
    fun timeLikeSongTitleWithArtistIsKept() {
        val result = TrackParser.parse(
            listOf(
                box("11:11", 120f, 200f, 230f, 244f),
                box("Taeyeon", 122f, 254f, 280f, 286f),
                box("晴天 - 周杰伦", 120f, 380f, 500f, 424f),
            ),
            1080f,
            1200f,
        )
        assertEquals(listOf("11:11", "晴天"), result.tracks.map { it.title })
        assertEquals(listOf("Taeyeon", "周杰伦"), result.tracks.map { it.artist })
    }

    @Test
    fun secondaryLineRepeatingTitleKeepsOnlyArtist() {
        val result = parse(
            line("海屿你", 100f, height = 46f),
            line("Ho海屿你-马也Crabbit", 162f, left = 84f, height = 36f),
            line("江南", 240f, height = 46f),
            line("|林俊杰-第二天堂", 302f, left = 84f, height = 36f),
        )
        assertEquals(listOf("海屿你", "江南"), result.tracks.map { it.title })
        assertEquals(listOf("马也Crabbit", "林俊杰"), result.tracks.map { it.artist })
    }

    @Test
    fun artistFirstLayoutWithRepeatedSubtitleIsSwapped() {
        val result = parse(
            line("Alex Schulz - Don't worry", 100f, height = 54f),
            line("Alex Schulz", 166f, left = 84f, height = 32f),
            line("Alex Schulz - Much Better", 260f, height = 54f),
            line("Much Better", 326f, left = 84f, height = 32f),
        )
        assertEquals(listOf("Don't worry", "Much Better"), result.tracks.map { it.title })
        assertEquals(listOf("Alex Schulz", "Alex Schulz"), result.tracks.map { it.artist })
    }

    @Test
    fun countsLineWithChineseSuffixAndGarbledPlayAllAreDropped() {
        val result = parse(
            line("攝放全部", 100f),
            line("185首歌曲大于5小时", 150f),
            line("晴天 - 周杰伦", 220f),
        )
        assertEquals(listOf("晴天"), result.tracks.map { it.title })
    }

    @Test
    fun singleLetterBadgesAreStrippedButRealNamesSurvive() {
        val result = parse(
            line("In the End", 100f, height = 46f),
            line("H Linkin Park", 162f, left = 84f, height = 36f),
            line("Era", 240f, height = 46f),
            line("HIM", 302f, left = 84f, height = 36f),
        )
        assertEquals(listOf("Linkin Park", "HIM"), result.tracks.map { it.artist })
    }
    @Test
    fun japaneseKanaTitlesAndArtistsSurvive() {
        val result = parse(
            line("桜唄", 100f, height = 46f),
            line("yu-yu", 162f, left = 84f, height = 36f),
            line("たしかなこと", 240f, height = 46f),
            line("小田和正", 302f, left = 84f, height = 36f),
            line("Lemon", 380f, height = 46f),
            line("米津玄師(よねづけんし)", 442f, left = 84f, height = 36f),
        )
        assertEquals(listOf("桜唄", "たしかなこと", "Lemon"), result.tracks.map { it.title })
        assertEquals(listOf("yu-yu", "小田和正", "米津玄師(よねづけんし)"), result.tracks.map { it.artist })
    }

    @Test
    fun koreanPlaylistKeepsHangulTitlesAndStripsBadges() {
        val result = parse(
            line("퀸카 (Queencard)", 100f, height = 46f),
            line("(여자)아이들", 162f, left = 84f, height = 36f),
            line("3 UNFORGIVEN (feat. Nile R", 240f, height = 46f),
            line("- LE SSERAFIM", 302f, left = 84f, height = 36f),
            line("사랑을 했다 (LOVE SCENARIO)", 380f, height = 46f),
            line("iKON (아이콘)", 442f, left = 84f, height = 36f),
        )
        assertEquals(
            listOf("퀸카 (Queencard)", "UNFORGIVEN (feat. Nile R", "사랑을 했다 (LOVE SCENARIO)"),
            result.tracks.map { it.title },
        )
        assertEquals(listOf("(여자)아이들", "LE SSERAFIM", "iKON (아이콘)"), result.tracks.map { it.artist })
    }

    @Test
    fun traditionalChineseBadgesAndIconsAreStripped() {
        val result = parse(
            line("Wish You Were Here", 100f, height = 46f),
            line("VIP) (SQ Pink Floyd", 162f, left = 84f, height = 36f),
            line("暮春秋色", 240f, height = 46f),
            line("●o8窦唯", 302f, left = 84f, height = 36f),
        )
        assertEquals(listOf("Wish You Were Here", "暮春秋色"), result.tracks.map { it.title })
        assertEquals(listOf("Pink Floyd", "窦唯"), result.tracks.map { it.artist })
    }

    @Test
    fun englishBadgePrefixesAreStrippedFromArtist() {
        val result = parse(
            line("The Nights", 100f, height = 46f),
            line("Hi-Res) Avicii", 162f, left = 84f, height = 36f),
            line("That Girl", 240f, height = 46f),
            line("HI-Res) OLLy Murs", 302f, left = 84f, height = 36f),
        )
        assertEquals(listOf("Avicii", "OLLy Murs"), result.tracks.map { it.artist })
    }

    @Test
    fun shortTitleKeepsArtistWithDashAndKeepsSpacedTitle() {
        val result = parse(
            line("WILD", 100f, height = 46f),
            line("Troye Sivan-WILD", 162f, left = 84f, height = 36f),
            line("Summer Go Loco", 240f, height = 46f),
            line("Loco", 302f, left = 84f, height = 36f),
        )
        assertEquals(listOf("WILD", "Summer Go Loco"), result.tracks.map { it.title })
        assertEquals(listOf("Troye Sivan", "Loco"), result.tracks.map { it.artist })
    }

    @Test
    fun koreanNoiseFragmentsAreDropped() {
        val result = parse(
            line("소 31", 100f),
            line("1L", 140f),
            line("퀸카 (Queencard)", 220f, height = 46f),
            line("(여자)아이들", 282f, left = 84f, height = 36f),
        )
        assertEquals(listOf("퀸카 (Queencard)"), result.tracks.map { it.title })
    }

    @Test
    fun croppedLastRowInBottomStripIsRescued() {
        val imageH = 1400f
        val blocks = mutableListOf<OcrBlock>()
        val tops = (0 until 6).map { 204f + it * 220f }
        for ((i, top) in tops.withIndex()) {
            blocks.add(line("歌曲$i", top, left = 120f, height = 44f))
            blocks.add(line("艺人$i", top + 50f, left = 128f, height = 30f))
        }
        val result = TrackParser.parse(blocks, width, imageH)
        assertEquals((0 until 6).map { "歌曲$it" }, result.tracks.map { it.title })
        assertEquals((0 until 6).map { "艺人$it" }, result.tracks.map { it.artist })
    }

    @Test
    fun miniPlayerInBottomBandIsStillDropped() {
        val imageH = 1400f
        val blocks = mutableListOf<OcrBlock>()
        for (i in 0 until 4) {
            val top = 190f + i * 230f
            blocks.add(line("歌曲$i", top, left = 120f, height = 46f))
            blocks.add(line("艺人$i", top + 52f, left = 128f, height = 34f))
        }
        blocks.add(line("正在播放的歌", 1290f, left = 116f, height = 32f))
        blocks.add(line("歌手甲", 1332f, left = 120f, height = 26f))
        val result = TrackParser.parse(blocks, width, imageH)
        assertEquals(listOf("歌曲0", "歌曲1", "歌曲2", "歌曲3"), result.tracks.map { it.title })
    }

    @Test
    fun bracketedArtistAndNoiseTagAreSplitFromAlbum() {
        val result = parse(
            line("Missing U", 100f, height = 46f),
            line("(서진영).요름향기", 162f, left = 84f, height = 36f),
            line("Positive Rush", 240f, height = 46f),
            line("(HE9 ) Adam Salkeld", 302f, left = 84f, height = 36f),
            line("퀸카 (Queencard)", 380f, height = 46f),
            line("(여자)아이들", 442f, left = 84f, height = 36f),
        )
        assertEquals(listOf("Missing U", "Positive Rush", "퀸카 (Queencard)"), result.tracks.map { it.title })
        assertEquals(listOf("서진영", "Adam Salkeld", "(여자)아이들"), result.tracks.map { it.artist })
    }

    @Test
    fun strayArtistOnlyRowWhoseNameIsKnownIsDropped() {
        val result = parse(
            line("小幸运", 100f, height = 46f),
            line("田馥甄", 158f, left = 84f, height = 36f),
            line("國林宥嘉-感官/世界", 230f, left = 84f, height = 38f),
            line("浪费", 360f, height = 46f),
            line("林宥嘉", 416f, left = 84f, height = 36f),
        )
        assertEquals(listOf("小幸运", "浪费"), result.tracks.map { it.title })
        assertEquals(listOf("田馥甄", "林宥嘉"), result.tracks.map { it.artist })
    }

    @Test
    fun indentedArtistRowIsNotSwallowedIntoPreviousWrappedTitle() {
        val result = parse(
            line("Lost In The Moment", 100f, left = 120f, height = 50f),
            line("GE Jim Adkins City Streets", 165f, left = 130f, height = 44f),
            line("벌써일년", 235f, left = 110f, height = 52f),
            line("Brown Eyes", 300f, left = 350f, height = 44f),
        )
        assertEquals(listOf("Lost In The Moment", "벌써일년"), result.tracks.map { it.title })
        assertEquals(listOf("GE Jim Adkins City Streets", "Brown Eyes"), result.tracks.map { it.artist })
    }
    @Test
    fun numericTitleWithSecondaryLineIsKept() {
        val result = parse(
            line("17", 100f, left = 120f, height = 46f),
            line("椎名林檎 - 罪と罰", 156f, left = 120f, height = 36f),
            line("2:23 AM", 240f, left = 120f, height = 46f),
            line("しゃろう - 2:23 AM", 296f, left = 120f, height = 36f),
            line("李白", 380f, left = 120f, height = 46f),
            line("李荣浩 - 模特", 436f, left = 120f, height = 36f),
        )
        assertEquals(listOf("17", "2:23 AM", "李白"), result.tracks.map { it.title })
        assertEquals(listOf("椎名林檎", "しゃろう", "李荣浩"), result.tracks.map { it.artist })
    }

    @Test
    fun duplicateOcrBlocksAndBadgeOnlyArtistAreCleaned() {
        val result = parse(
            line("天天", 100f, left = 120f, height = 46f),
            line("天天", 100f, left = 120f, height = 46f),
            line("Sa - I'm OK", 156f, left = 120f, height = 36f),
            line("普通朋友", 240f, left = 120f, height = 46f),
            line("sa 1 - Sound & Sight", 296f, left = 120f, height = 36f),
        )
        assertEquals(listOf("天天", "普通朋友"), result.tracks.map { it.title })
        assertEquals(listOf("", ""), result.tracks.map { it.artist })
        assertEquals(listOf("I'm OK", "Sound & Sight"), result.tracks.map { it.album })
    }

    @Test
    fun wrappedTitleWithSmallerSecondLineIsMerged() {
        val result = parse(
            line("Purple Yellow Red and", 100f, left = 120f, height = 44f),
            line("Blue", 154f, left = 120f, height = 35f),
            line("sa Portugal. The Man - Purple .", 199f, left = 122f, height = 30f),
            line("A Trick of the Light", 280f, left = 120f, height = 44f),
            line("HR Villagers - A Trick of the Light", 334f, left = 120f, height = 30f),
        )
        assertEquals(listOf("Purple Yellow Red and Blue", "A Trick of the Light"), result.tracks.map { it.title })
        assertEquals(listOf("Portugal. The Man", "Villagers"), result.tracks.map { it.artist })
    }

    @Test
    fun wrappedDotTitleIsMergedWithSpace() {
        val result = parse(
            line("Merry Christmas Mr.", 100f, left = 120f, height = 44f),
            line("Lawrence", 154f, left = 120f, height = 35f),
            line("sa Brussels Philharmonic - Some Kind", 199f, left = 122f, height = 30f),
            line("Early Summer", 280f, left = 120f, height = 44f),
            line("HR Ryo Fukui - Scenery", 334f, left = 120f, height = 30f),
        )
        assertEquals(listOf("Merry Christmas Mr. Lawrence", "Early Summer"), result.tracks.map { it.title })
        assertEquals(listOf("Brussels Philharmonic", "Ryo Fukui"), result.tracks.map { it.artist })
    }

    @Test
    fun topHeaderNoiseAndOrphanArtistLineAreDropped() {
        val imageW = 1440f
        val imageH = 3200f
        val blocks = listOf(
            line("歌曲aman", 187f, left = 248f, height = 87f),
            line("国蔡徐坤-Deadman", 286f, left = 274f, height = 42f),
            line("は691", 391f, left = 95f, height = 51f),
            line("TN", 392f, left = 1127f, height = 50f),
            line("Light Switch", 708f, left = 276f, height = 50f),
            line("HR Charlie Puth - Light Switch", 770f, left = 276f, height = 38f),
            line("Crystal Skies (Sped Up)", 966f, left = 276f, height = 50f),
            line("sa VXLLAIN/Igres - Crystal", 1028f, left = 276f, height = 38f),
            line("17", 1222f, left = 275f, height = 44f),
            line("国推名林擒 -罪と罰", 1294f, left = 274f, height = 42f),
        )
        val result = TrackParser.parse(blocks, imageW, imageH)
        assertEquals(listOf("Light Switch", "Crystal Skies (Sped Up)", "17"), result.tracks.map { it.title })
        assertEquals(listOf("Charlie Puth", "VXLLAIN/Igres", "推名林擒"), result.tracks.map { it.artist })
    }
}
