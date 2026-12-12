package com.sourcemusic.app.ui

import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.model.SearchItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val items: List<SearchItem> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
)

/** Catalog search: 300 ms debounce, 50 results per page, append-on-scroll pagination. */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val repo: SevenDigitalRepository,
    private val scope: CoroutineScope,
    debounceMs: Long = DEBOUNCE_MS,
) {
    private val queryFlow = MutableStateFlow("")
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state
    private var pageJob: Job? = null

    init {
        scope.launch {
            queryFlow.debounce(debounceMs).distinctUntilChanged().collectLatest { q ->
                pageJob?.cancel()
                if (q.isBlank()) {
                    _state.value = SearchUiState(query = q)
                } else {
                    load(q, 1, replace = true)
                }
            }
        }
    }

    fun onQueryChange(q: String) {
        _state.value = _state.value.copy(query = q)
        queryFlow.value = q
    }

    fun loadNextPage() {
        val s = _state.value
        if (s.loading || !s.hasMore || s.query.isBlank()) return
        pageJob = scope.launch { load(s.query, s.page + 1, replace = false) }
    }

    private suspend fun load(q: String, page: Int, replace: Boolean) {
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            val result = repo.search(q, page, SevenDigitalRepository.PAGE_SIZE)
            val items = if (replace) result.items else _state.value.items + result.items
            _state.value = _state.value.copy(items = items, page = result.page, hasMore = result.hasMore, loading = false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.value = _state.value.copy(loading = false, error = e.message ?: "Search failed")
        }
    }

    companion object {
        const val DEBOUNCE_MS = 300L
    }
}
