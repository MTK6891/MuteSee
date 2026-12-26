package com.mutesee.core.source

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PrecheckCrossSourceTest {
    private fun song(source: String, rid: String = "1") =
        SongItem(source = source, rid = rid, name = "晴天", artist = "周杰伦")

    private fun result(source: String, items: List<SongItem>) = SearchResult(
        source = source,
        page = 1,
        count = items.size,
        items = items,
        method = "test",
    )

    private fun resolved(source: String, level: String) = ResolveResult(
        source = source,
        rid = "r",
        level = level,
        url = "https://cdn/$source/$level",
    )

    private val others = listOf("kw", "tx", "kg", "wy")

    @Test
    fun explicitTierMovesToAnotherPlatformWhenOriginalIsEncrypted() = runTest {
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                if (source == "kw") throw SourceException("encrypted", code = "ENCRYPTED")
                resolved(source, level)
            },
            search = { source, _ ->
                if (source == "tx") result(source, listOf(song("tx", "77"))) else result(source, emptyList())
            },
            availableSources = { others },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "lossless", "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("tx", outcome.source)
        assertEquals("77", outcome.rid)
        assertEquals("lossless", outcome.levelActual)
        assertTrue(outcome.switched)
        assertFalse(outcome.degraded)
        assertFalse(outcome.noSourceForLevel)
    }

    @Test
    fun noPlatformHasTierFallsBackAndMarksNoSourceForLevel() = runTest {
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                when {
                    source == "kw" && level == "lossless" -> throw SourceException("encrypted", code = "ENCRYPTED")
                    source == "tx" && level == "lossless" -> throw SourceException("gone", code = "NO_RESOURCE")
                    // Only the matched platform offers a lower level; the other candidate doesn't.
                    source == "kw" && level == "exhigh" -> resolved(source, level)
                    else -> throw SourceException("gone", code = "NO_RESOURCE")
                }
            },
            search = { source, _ ->
                if (source == "tx") result(source, listOf(song("tx", "77"))) else result(source, emptyList())
            },
            availableSources = { others },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "lossless", "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("kw", outcome.source)
        assertEquals("exhigh", outcome.levelActual)
        assertTrue(outcome.degraded)
        assertTrue(outcome.noSourceForLevel)
        assertFalse(outcome.switched)
    }

    @Test
    fun fallbackUsesAnotherPlatformWhenOriginalHasNoLowerLevel() = runTest {
        var searched = 0
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                when {
                    source == "mg" -> throw SourceException("no", code = "NO_RESOURCE")
                    source == "kg" && level == "lossless" -> throw SourceException("no", code = "NO_RESOURCE")
                    source == "kg" && level == "exhigh" -> resolved(source, level)
                    else -> throw SourceException("no", code = "NO_RESOURCE")
                }
            },
            search = { source, _ ->
                searched++
                if (source == "kg") result(source, listOf(song("kg", "9"))) else result(source, emptyList())
            },
            availableSources = { listOf("mg", "kg", "kw") },
            clock = { 1_000L },
        )
        // 咪咕只有 standard，请求 lossless 时先找其他平台；酷狗 lossless 失败后再落到 exhigh。
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "mg", "1", "lossless", "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("kg", outcome.source)
        assertEquals("exhigh", outcome.levelActual)
        assertTrue(outcome.degraded)
        assertTrue(outcome.noSourceForLevel)
        assertTrue(outcome.switched)
        assertTrue(searched > 0)
    }

    @Test
    fun sameFactoryTierUnderLocalNameIsNotADowngrade() = runTest {
        var searched = 0
        val manager = PrecheckManager(
            resolve = { source, _, level -> resolved(source, level) },
            search = { _, _ -> searched++; result("x", emptyList()) },
            availableSources = { others },
            clock = { 1_000L },
        )
        // NetEase names the Master tier "jymaster"; choosing Master there must not be
        // reported as "no source has this quality".
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "wy", "1", "master", "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("wy", outcome.source)
        assertEquals("jymaster", outcome.levelActual)
        assertFalse(outcome.degraded)
        assertFalse(outcome.noSourceForLevel)
        assertFalse(outcome.switched)
        assertEquals(0, searched)
    }

    @Test
    fun otherPlatformSameTierCountsAsKeepingTheChosenQuality() = runTest {
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                if (source == "kw") throw SourceException("no", code = "NO_RESOURCE")
                resolved(source, level)
            },
            search = { source, _ ->
                if (source == "wy") result(source, listOf(song("wy", "88"))) else result(source, emptyList())
            },
            availableSources = { others },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "master", "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("wy", outcome.source)
        assertEquals("88", outcome.rid)
        assertEquals("jymaster", outcome.levelActual)
        assertTrue(outcome.switched)
        assertFalse(outcome.degraded)
        assertFalse(outcome.noSourceForLevel)
    }

    @Test
    fun autoPicksHighestPlayableLevelAndNeverSearchesOtherPlatforms() = runTest {
        var searched = 0
        val attempts = mutableListOf<String>()
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                attempts += level
                // 酷我 master / atmos_plus / atmos 加密，lossless 可用。
                if (level == "master" || level == "atmos_plus" || level == "atmos") {
                    throw SourceException("encrypted", code = "ENCRYPTED")
                }
                resolved(source, level)
            },
            search = { _, _ ->
                searched++
                result("x", emptyList())
            },
            availableSources = { others },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", LevelPolicy.AUTO_LEVEL, "晴天", "周杰伦")),
        ).single()
        assertEquals(PrecheckState.Available, outcome.state)
        assertEquals("lossless", outcome.levelActual)
        assertEquals("kw", outcome.source)
        assertFalse(outcome.degraded)
        assertFalse(outcome.noSourceForLevel)
        assertFalse(outcome.switched)
        assertEquals(0, searched)
        assertEquals(listOf("master", "atmos_plus", "atmos", "lossless"), attempts)
    }

    @Test
    fun autoFailsWhenEveryLevelOfThePlatformFails() = runTest {
        val manager = PrecheckManager(
            resolve = { _, _, _ -> throw SourceException("encrypted", code = "ENCRYPTED") },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", LevelPolicy.AUTO_LEVEL)),
        ).single()
        assertEquals(PrecheckState.Encrypted, outcome.state)
        assertEquals(LevelPolicy.AUTO_LEVEL, outcome.levelRequested)
    }

    @Test
    fun crossSourceNeedsTitleAndAvailableSources() = runTest {
        val searched = AtomicInteger(0)
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                if (source == "kw" && level == "lossless") {
                    throw SourceException("encrypted", code = "ENCRYPTED")
                }
                resolved(source, level)
            },
            search = { _, _ ->
                searched.incrementAndGet()
                result("tx", listOf(song("tx", "77")))
            },
            availableSources = { emptyList() },
            clock = { 1_000L },
        )
        val outcome = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "lossless", "晴天", "周杰伦")),
        ).single()
        assertTrue(outcome.noSourceForLevel)
        assertEquals("kw", outcome.source)
        assertEquals("exhigh", outcome.levelActual)
        assertEquals(0, searched.get())
    }

    @Test
    fun autoFallbackOffKeepsTheOriginalFailure() = runTest {
        val manager = PrecheckManager(
            resolve = { source, _, level ->
                if (source == "kw") throw SourceException("encrypted", code = "ENCRYPTED")
                resolved(source, level)
            },
            search = { source, _ ->
                if (source == "tx") result(source, listOf(song("tx", "77"))) else result(source, emptyList())
            },
            availableSources = { others },
            clock = { 1_000L },
        )
        // 换源拿到的仍是所选的精确档位，因此 autoFallback=false 也允许；
        // 但没有平台提供完好档位时不能自行降档。
        val switched = manager.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "lossless", "晴天", "周杰伦")),
            autoFallback = false,
        ).single()
        assertEquals(PrecheckState.Available, switched.state)
        assertEquals("tx", switched.source)
        assertTrue(switched.switched)

        val allFail = PrecheckManager(
            resolve = { _, _, _ -> throw SourceException("encrypted", code = "ENCRYPTED") },
            availableSources = { others },
            clock = { 1_000L },
        )
        val failed = allFail.precheck(
            listOf(PrecheckRequest("a", "kw", "1", "lossless", "晴天", "周杰伦")),
            autoFallback = false,
        ).single()
        assertEquals(PrecheckState.Encrypted, failed.state)
        assertNull(failed.levelActual?.takeIf { it != "lossless" })
        assertFalse(failed.degraded)
    }
}
