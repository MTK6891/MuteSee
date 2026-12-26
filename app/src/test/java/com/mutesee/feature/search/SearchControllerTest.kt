package com.mutesee.feature.search

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.mutesee.core.source.SearchResult
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.SourceException
import com.mutesee.core.source.SourceSearchOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchControllerTest {
    private fun kotlinx.coroutines.test.TestScope.newController(
        block: suspend (String, (SourceSearchOutcome) -> Unit) -> List<SourceSearchOutcome>,
    ) = SearchController(CoroutineScope(UnconfinedTestDispatcher(testScheduler)), block)

    private fun outcome(source: String, count: Int) = SourceSearchOutcome(
        source = source,
        result = SearchResult(
            source = source,
            page = 1,
            count = count,
            items = (1..count).map { SongItem(source = source, rid = it.toString(), name = "Song $it") },
            method = "test",
        ),
    )

    @Test
    fun blankQueryDoesNothing() = runTest {
        var calls = 0
        val controller = newController { _, _ ->
            calls++
            emptyList()
        }
        controller.queryState.setTextAndPlaceCursorAtEnd("   ")
        controller.search()
        advanceUntilIdle()
        assertEquals(0, calls)
        assertEquals("", controller.keyword)
        assertFalse(controller.searching)
    }

    @Test
    fun searchStreamsOutcomesAndMarksFailures() = runTest {
        val controller = newController { keyword, onProgress ->
            assertEquals("晴天", keyword)
            val kw = outcome("kw", 3)
            onProgress(kw)
            listOf(kw, SourceSearchOutcome("kg", error = SourceException("boom", code = "NETWORK")))
        }
        controller.queryState.setTextAndPlaceCursorAtEnd(" 晴天 ")
        controller.search()
        advanceUntilIdle()

        assertFalse(controller.searching)
        assertEquals("晴天", controller.keyword)
        assertEquals(ALL_PLATFORMS, controller.selectedPlatform)
        val summaries = platformSummaries(controller.outcomes, searching = false)
        assertEquals(3, summaries.first { it.id == "kw" }.count)
        assertEquals(PlatformLoadState.Failed, summaries.first { it.id == "kg" }.state)
        assertEquals(PlatformLoadState.Failed, summaries.first { it.id == "wy" }.state)
        assertEquals(3, totalSongCount(summaries))
    }

    @Test
    fun newSearchCancelsOldOneAndResetsResults() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val controller = newController { keyword, onProgress ->
            calls++
            if (calls == 1) {
                gate.await()
                listOf(outcome("kw", 9))
            } else {
                assertEquals("后来", keyword)
                listOf(outcome("kw", 1))
            }
        }
        controller.queryState.setTextAndPlaceCursorAtEnd("晴天")
        controller.search()
        runCurrent()
        assertTrue(controller.searching)

        controller.queryState.setTextAndPlaceCursorAtEnd("后来")
        controller.search()
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(controller.searching)
        assertEquals("后来", controller.keyword)
        assertEquals(1, controller.outcomes["kw"]?.result?.count)
    }

    @Test
    fun platformSelectionAndClearWork() = runTest {
        val controller = newController { _, _ -> emptyList() }
        controller.queryState.setTextAndPlaceCursorAtEnd("abc")
        controller.selectPlatform("kw")
        assertEquals("kw", controller.selectedPlatform)
        controller.clearQuery()
        assertEquals("", controller.queryText)
    }
}
