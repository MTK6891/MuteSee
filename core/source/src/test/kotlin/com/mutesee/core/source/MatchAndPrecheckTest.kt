package com.mutesee.core.source

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MatchAndPrecheckTest {
    private fun song(
        source: String = "kw",
        rid: String = "1",
        name: String = "晴天",
        artist: String = "周杰伦",
    ) = SongItem(source = source, rid = rid, name = name, artist = artist)

    private fun searchResult(source: String, items: List<SongItem>) = SearchResult(
        source = source,
        page = 1,
        count = items.size,
        items = items,
        method = "test",
    )

    // ---- scoring ----

    @Test
    fun normalizeFoldsWidthCaseAndDropsPunctuation() {
        assertEquals("周杰伦晴天", MatchScorer.normalize(" 周杰伦 - 晴天！"))
        assertEquals("abc123", MatchScorer.normalize("ＡＢＣ　123"))
    }

    @Test
    fun similarityIsDiceOnCharacterBigrams() {
        assertEquals(1.0, MatchScorer.similarity("晴天", "晴天"), 1e-9)
        assertEquals(0.0, MatchScorer.similarity("晴天", "稻香"), 1e-9)
        assertEquals(0.5, MatchScorer.similarity("晴天", "晴天娃娃"), 1e-9)
        assertEquals(0.0, MatchScorer.similarity("", "晴天"), 1e-9)
    }

    @Test
    fun scoreUsesTitleOnlyWhenArtistIsBlank() {
        val value = MatchScorer.score("晴天", "", song(name = "晴天娃娃", artist = "随便"))
        assertEquals(0.9 * 0.5, value, 1e-9)
    }

    @Test
    fun scoreAppliesVariantPenalties() {
        val plain = song(name = "晴天", artist = "周杰伦")
        val live = song(name = "晴天 (Live)", artist = "周杰伦")
        assertTrue(
            MatchScorer.score("晴天", "周杰伦", live) <
                MatchScorer.score("晴天", "周杰伦", plain),
        )
        val queryWithLive = MatchScorer.score("晴天 Live", "周杰伦", plain)
        val queryPlain = MatchScorer.score("晴天", "周杰伦", plain)
        assertTrue(queryWithLive < queryPlain)
    }

    @Test
    fun rankingDropsWeakCandidatesAndCapsAtSix() {
        val songs = (1..8).map { song(rid = "r$it", name = "晴天", artist = "周杰伦") } +
            song(rid = "weak", name = "完全不同", artist = "别人")
        val result = MatchScorer.rank(songs, "晴天", "周杰伦")
        assertEquals(6, result.candidates.size)
        assertEquals(MatchStatus.Matched, result.status)
        assertTrue(result.candidates.none { it.song.rid == "weak" })
    }

    @Test
    fun thresholdBetweenFourFiveAndSixNeedsConfirm() {
        val songs = listOf(song(name = "晴天娃娃", artist = ""))
        val result = MatchScorer.rank(songs, "晴天", "")
        assertEquals(MatchStatus.NeedsConfirm, result.status)
        assertEquals(1, result.candidates.size)
        assertEquals(0.45, result.candidates.first().score, 1e-9)
    }

    @Test
    fun unmatchedWhenNothingClearsThreshold() {
        val result = MatchScorer.rank(listOf(song(name = "稻香", artist = "周杰伦")), "晴天", "周杰伦")
        assertEquals(MatchStatus.Unmatched, result.status)
        assertTrue(result.candidates.isEmpty())
    }

    @Test
    fun tiesFollowPlatformPriority() {
        val tx = song(source = "tx", rid = "t1")
        val kw = song(source = "kw", rid = "k1")
        val result = MatchScorer.rank(listOf(tx, kw), "晴天", "周杰伦")
        assertEquals(listOf("kw", "tx"), result.candidates.map { it.song.source })
    }

    // ---- match service ----

    @Test
    fun matchSearchesPlatformsCachesAndReportsFailures() = runTest {
        var now = 1_000L
        val calls = mutableListOf<String>()
        val service = MatchService(
            search = { source, keyword ->
                calls += "$source:$keyword"
                when (source) {
                    "kw" -> searchResult("kw", listOf(song(source = "kw", rid = "1")))
                    "tx" -> searchResult("tx", listOf(song(source = "tx", rid = "2")))
                    else -> throw SourceException("down", code = "NETWORK")
                }
            },
            clock = { now },
        )
        val first = service.match("晴天", "周杰伦")
        assertEquals(2, first.result.candidates.size)
        assertEquals("kw", first.result.best?.song?.source)
        assertEquals("NETWORK", first.errors["wy"])
        assertEquals(3, calls.size)
        assertEquals("kw:晴天 周杰伦", calls.first())

        val second = service.match("晴天", "周杰伦")
        assertEquals(first.result, second.result)
        assertEquals(3, calls.size)

        now += MatchService.DEFAULT_CACHE_TTL_MS + 1
        service.match("晴天", "周杰伦")
        assertEquals(6, calls.size)
    }

    @Test
    fun traditionalCharactersFoldToSimplifiedForMatchingAndQueries() {
        assertEquals(1.0, MatchScorer.similarity("愛愛愛", "爱爱爱"), 1e-9)
        assertEquals("带我走 杨丞琳", MatchService.queryKeyword("帶我走", "楊丞琳"))
        val result = MatchScorer.rank(
            listOf(song(name = "爱爱爱", artist = "方大同")),
            "愛愛愛",
            "方大同",
        )
        assertEquals(MatchStatus.Matched, result.status)
    }

    @Test
    fun matchRetriesWithTitleWhenCombinedQueryFails() = runTest {
        val keywords = mutableListOf<String>()
        val service = MatchService(
            search = { source, keyword ->
                keywords += keyword
                when {
                    keyword.contains("带我走") && !keyword.contains("榻") ->
                        searchResult(source, listOf(song(source = source, rid = "ok", name = "带我走", artist = "杨丞琳")))
                    else -> searchResult(source, emptyList())
                }
            },
            clock = { 0L },
        )
        val out = service.match("帶我走", "榻丞琳")
        assertEquals(MatchStatus.Matched, out.result.status)
        assertEquals("带我走 榻丞琳", MatchService.queryKeyword("帶我走", "榻丞琳"))
        assertTrue(keywords.any { it == "带我走" })
    }

    @Test
    fun matchRetriesWithArtistWhenTitleAndCombinedFail() = runTest {
        val keywords = mutableListOf<String>()
        val service = MatchService(
            search = { source, keyword ->
                keywords += keyword
                if (keyword == "孙燕姿") {
                    searchResult(source, listOf(song(source = source, rid = "ok", name = "我不难过", artist = "孙燕姿")))
                } else {
                    searchResult(source, emptyList())
                }
            },
            clock = { 0L },
        )
        val out = service.match("我不雞過", "孙燕姿")
        assertEquals(MatchStatus.Matched, out.result.status)
        assertEquals("我不难过", out.result.best?.song?.name)
        assertTrue(keywords.contains("我不鸡过"))
        assertTrue(keywords.contains("孙燕姿"))
    }

    // ---- level policy ----

    @Test
    fun levelsAreListedHighestFirst() {
        assertEquals(
            listOf("master", "atmos_plus", "atmos", "lossless", "exhigh", "standard"),
            LevelPolicy.levelsHighToLow("kw"),
        )
        assertTrue(LevelPolicy.supports("kw", "lossless"))
        assertFalse(LevelPolicy.supports("kw", "hires"))
    }

    @Test
    fun closestLevelKeepsSupportedAndFallsBackToNearestLowerOnTie() {
        assertEquals("lossless", LevelPolicy.closestLevel("tx", "lossless"))
        // tx has no hires; lossless (tier 2) and sur (tier 4) are equally close, prefer lower.
        assertEquals("lossless", LevelPolicy.closestLevel("tx", "hires"))
        assertEquals("standard", LevelPolicy.closestLevel("mg", "master"))
        assertNull(LevelPolicy.closestLevel(null, "master"))
    }

    @Test
    fun sameQualityTierMapsToPlatformSpecificNames() {
        assertEquals("master", LevelPolicy.levelAtTier("kw", "master"))
        assertEquals("jymaster", LevelPolicy.levelAtTier("wy", "master"))
        assertEquals("atmos", LevelPolicy.levelAtTier("kw", "clear"))
        org.junit.Assert.assertNull(LevelPolicy.levelAtTier("tx", "hires"))
        org.junit.Assert.assertNull(LevelPolicy.levelAtTier("mg", "lossless"))
    }

    @Test
    fun downgradeChainIsOrderedByTierEvenWhenPlatformListIsNot() {
        assertEquals(
            listOf("jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh", "standard"),
            LevelPolicy.downgradeChain("wy", "master"),
        )
    }

    @Test
    fun downgradeChainNeverGoesAboveRequestedLevel() {
        assertEquals(listOf("lossless", "exhigh", "standard"), LevelPolicy.downgradeChain("kw", "lossless"))
        assertEquals(listOf("master", "atmos_plus", "atmos", "lossless", "exhigh", "standard"), LevelPolicy.downgradeChain("kw", "master"))
        assertEquals(listOf("lossless", "exhigh", "standard"), LevelPolicy.downgradeChain("tx", "hires"))
        assertEquals(listOf("standard"), LevelPolicy.downgradeChain("mg", "lossless"))
    }

    // ---- precheck ----

    private fun resolved(source: String, level: String, needDecrypt: Boolean = false, mode: String = "direct") =
        ResolveResult(
            source = source,
            rid = "r",
            level = level,
            url = if (needDecrypt) "https://x" else "https://cdn/$source/$level",
            needDecrypt = needDecrypt,
            playbackMode = mode,
        )

    @Test
    fun precheckClassifiesAvailableEncryptedNoResourceAndOther() = runTest {
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                when (source) {
                    "kw" -> resolved(source, level)
                    "tx" -> resolved(source, level, needDecrypt = true)
                    "wy" -> throw SourceException("no", code = "NO_RESOURCE")
                    else -> throw SourceException("boom", code = "TIMEOUT")
                }
            },
            clock = { 1_000L },
        )
        val requests = listOf(
            PrecheckRequest("a", "kw", "1", "lossless"),
            PrecheckRequest("b", "tx", "2", "lossless"),
            PrecheckRequest("c", "wy", "3", "lossless"),
            PrecheckRequest("d", "kg", "4", "lossless"),
        )
        val outcomes = manager.precheck(requests, autoFallback = true).associateBy { it.key }
        assertEquals(PrecheckState.Available, outcomes.getValue("a").state)
        assertEquals("lossless", outcomes.getValue("a").levelActual)
        assertEquals(PrecheckState.Encrypted, outcomes.getValue("b").state)
        assertEquals(PrecheckState.NoResource, outcomes.getValue("c").state)
        assertEquals(PrecheckState.Other, outcomes.getValue("d").state)
        assertEquals("TIMEOUT", outcomes.getValue("d").reasonCode)
    }

    @Test
    fun precheckCachesSuccessForSixtyMinutes() = runTest {
        var now = 1_000L
        val calls = AtomicInteger(0)
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                calls.incrementAndGet()
                resolved(source, level)
            },
            clock = { now },
        )
        val request = PrecheckRequest("a", "kw", "1", "lossless")
        manager.precheck(listOf(request))
        manager.precheck(listOf(request))
        assertEquals(1, calls.get())
        assertEquals("https://cdn/kw/lossless", manager.cached("kw", "1", "lossless")?.url)

        now += PrecheckManager.DEFAULT_TTL_MS - 1
        manager.precheck(listOf(request))
        assertEquals(1, calls.get())

        now += 2
        manager.precheck(listOf(request))
        assertEquals(2, calls.get())
    }

    @Test
    fun precheckHandlesUnsupportedLevelByDowngradingWhenFallbackOn() = runTest {
        val requested = mutableListOf<String>()
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                requested += level
                resolved(source, level)
            },
            clock = { 1_000L },
        )
        val request = PrecheckRequest("a", "mg", "1", "lossless")
        val on = manager.precheck(listOf(request), autoFallback = true).single()
        assertEquals(PrecheckState.Available, on.state)
        assertTrue(on.degraded)
        assertEquals("standard", on.levelActual)
        assertEquals(listOf("standard"), requested)

        requested.clear()
        val off = manager.precheck(listOf(request), autoFallback = false).single()
        assertEquals(PrecheckState.Other, off.state)
        assertEquals("INVALID_LEVEL", off.reasonCode)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun precheckCapsResolveConcurrencyAtTwo() = runTest {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                val now = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, now) }
                delay(30)
                active.decrementAndGet()
                resolved(source, level)
            },
            clock = { 1_000L },
        )
        val requests = (1..6).map { PrecheckRequest("k$it", "kw", "$it", "lossless") }
        val outcomes = manager.precheck(requests, autoFallback = true)
        assertEquals(6, outcomes.size)
        assertTrue("concurrency was ${maxActive.get()}", maxActive.get() <= 2)
        assertEquals(2, maxActive.get())
    }

    @Test
    fun multiArtistCreditsScoreAgainstEachPerformer() {
        val song = SongItem(
            source = "tx",
            rid = "1",
            name = "Always Online",
            artist = "林俊杰 / JJ陆",
        )
        assertEquals(1.0, MatchScorer.artistSimilarity("林俊杰", song.artist), 1e-9)
        assertTrue(MatchScorer.score("Always Online", "林俊杰", song) > 0.9)
    }

    @Test
    fun contradictingArtistIsNotAutoMatched() {
        val song = SongItem(source = "kw", rid = "1", name = "晴天", artist = "林俊杰")
        val score = MatchScorer.score("晴天", "周杰伦", song)
        assertTrue(score < MatchScorer.CONFIRM_SCORE)
        val result = MatchScorer.rank(listOf(song), "晴天", "周杰伦")
        assertEquals(MatchStatus.NeedsConfirm, result.status)
    }

    @Test
    fun unrelatedTitleIsNotAutoMatchedEvenWithExactArtist() {
        val song = SongItem(source = "kw", rid = "1", name = "稻香", artist = "周杰伦")
        val score = MatchScorer.score("完全认错的字", "周杰伦", song)
        assertTrue(score < MatchScorer.CONFIRM_SCORE)
    }

    @Test
    fun chorusLocatorFindsFirstRepeatedLyricLine() {
        val lyrics = Lyrics(
            lines = listOf(
                LyricLine(10_000, "主歌第一句"),
                LyricLine(30_000, "副歌核心句子"),
                LyricLine(45_000, "主歌第二句"),
                LyricLine(60_000, "副歌核心句子"),
            ),
            timed = true,
            provider = "test",
        )
        assertEquals(28_500L, ChorusLocator.startMs(lyrics, 180_000L))
    }

    @Test
    fun chorusLocatorFallsBackToThirdOfTrackWithoutLyrics() {
        assertEquals(59_400L, ChorusLocator.startMs(null, 180_000L))
        assertEquals(0L, ChorusLocator.startMs(null, 20_000L))
        assertEquals(30_000L, ChorusLocator.startMs(null, 0L))
    }
}
