package com.mutesee.feature.search

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mutesee.core.source.SourceSearchOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Owns the search tab state so it survives switching tabs. Results stream in platform by
 * platform; a new search cancels the previous one and ignores any late callbacks from it.
 */
@Stable
class SearchController(
    private val scope: CoroutineScope,
    private val searchAll: suspend (String, (SourceSearchOutcome) -> Unit) -> List<SourceSearchOutcome>,
) {
    val queryState = TextFieldState()

    /** Keyword of the search currently shown; empty before the first search. */
    var keyword by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    var outcomes by mutableStateOf<Map<String, SourceSearchOutcome>>(emptyMap())
        private set
    var selectedPlatform by mutableStateOf(ALL_PLATFORMS)
        private set

    private var job: Job? = null
    private var generation = 0

    val queryText: String get() = queryState.text.toString()

    fun search() {
        val text = queryText.trim()
        if (text.isEmpty()) return
        val token = ++generation
        job?.cancel()
        keyword = text
        outcomes = emptyMap()
        selectedPlatform = ALL_PLATFORMS
        searching = true
        job = scope.launch {
            try {
                val results = searchAll(text) { outcome ->
                    if (token == generation) {
                        outcomes = outcomes + (outcome.source to outcome)
                    }
                }
                if (token == generation) {
                    outcomes = outcomes + results.associateBy { it.source }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Missing platforms are reported as failed by platformSummaries once searching ends.
            } finally {
                if (token == generation) searching = false
            }
        }
    }

    fun clearQuery() {
        queryState.clearText()
    }

    fun selectPlatform(id: String) {
        selectedPlatform = id
    }
}
