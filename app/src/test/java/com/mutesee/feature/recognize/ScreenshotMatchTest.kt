package com.mutesee.feature.recognize

import com.mutesee.core.source.MatchCandidate
import com.mutesee.core.source.MatchResult
import com.mutesee.core.source.MatchStatus
import com.mutesee.core.source.SongItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotMatchTest {
    @Test
    fun clippedAliasRequiresBothTranslationAndSinger() {
        val noisy = "사2주히 (Not That Difere"
        val artist = "曲婉婷"
        assertEquals("Not That Difere", screenshotAlias(noisy, artist))
        val a = song("kw", "没有什么不同 (Not That Different)", artist)
        val b = song("tx", a.song.name, artist)
        assertEquals("没有什么不同", screenshotMatch(noisy, artist, result(a, b)).title)
        assertEquals(MatchStatus.NeedsConfirm, screenshotMatch(noisy, artist, result(a)).status)
        val wrong = song("kw", "别的歌 (Not That Easy)", artist)
        assertEquals(noisy, screenshotMatch(noisy, artist, result(wrong)).title)
        assertEquals(null, screenshotAlias("사랑을 했다 (LOVE SCENARIO)", artist))
    }

    @Test
    fun singerCorrectionNeedsMatchingTitle() {
        val a = song("kw", "帶我走", "楊丞琳")
        val b = song("tx", "帶我走", "楊丞琳")
        assertEquals("楊丞琳", screenshotMatch("帶我走", "揚丞琳", result(a, b)).artist)
        assertEquals("揚丞琳", screenshotMatch("帶我走", "揚丞琳", result(a)).artist)
    }

    private fun song(source: String, title: String, artist: String) =
        MatchCandidate(SongItem(source, "id", title, artist), 0.84)
    private fun result(vararg songs: MatchCandidate) = MatchResult(songs.toList(), MatchStatus.Matched)

    @Test
    fun typoNeedsAgreementFromDifferentSourcesAndMatchingSinger() {
        val a = song("kw", "海阔天空", "BEYOND")
        val b = song("tx", "海阔天空", "Beyond")
        val c = song("wy", "海阔星空", "Beyond")
        fun check(r: MatchResult) = screenshotMatch("海詞天空", "Beyond", r)
        assertEquals("海阔天空", check(result(a, b)).title)
        assertEquals(MatchStatus.NeedsConfirm, check(result(a, a)).status)
        assertEquals(MatchStatus.NeedsConfirm, check(result(a, b, c)).status)
        assertEquals("海詞天空", screenshotMatch("海詞天空", "另一位歌手", result(a, b)).title)
    }

    @Test
    fun differentArtistsWithSameTitleStayUnselected() {
        val a = song("kw", "唯一", "甲")
        val b = song("tx", "唯一", "乙")
        assertEquals(ScreenshotMatch("唯一", "", MatchStatus.NeedsConfirm), screenshotMatch("唯一", "", result(a,b)))
        assertEquals("甲", screenshotMatch("唯一", "", result(a)).artist)
        assertEquals("", screenshotMatch("唯一", "", result(a).copy(status = MatchStatus.NeedsConfirm)).artist)
    }

    @Test
    fun versionAndManualSpellingAreNotRewritten() {
        val version = song("kw", "海阔天空 (Live)", "甲")
        assertEquals("海阔天空", screenshotMatch("海阔天空", "甲", result(version)).title)
        assertEquals("晴天", screenshotMatch("晴天", "", MatchResult()).title)
    }
}
