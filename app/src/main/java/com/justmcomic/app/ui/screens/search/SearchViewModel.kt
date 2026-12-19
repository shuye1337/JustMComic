package com.justmcomic.app.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.model.SearchHistoryRecord
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.SearchHistoryRepository
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.app.ui.common.SearchQueryParser
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmOrderBy
import com.justmcomic.jm.JmSearchTarget
import com.justmcomic.jm.JmTimeRange
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SearchFilterState(
    val target: JmSearchTarget = JmSearchTarget.SITE,
    val orderBy: JmOrderBy = JmOrderBy.LATEST,
    val timeRange: JmTimeRange = JmTimeRange.ALL,
    val category: JmCategory = JmCategory.ALL,
    val subCategory: String? = null,
    val year: Int? = null,
    val month: Int? = null,
)

class SearchViewModel(
    initialQuery: String,
    initialTarget: JmSearchTarget,
    private val clientManager: JmClientManager,
    private val searchHistoryRepository: SearchHistoryRepository,
    offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    private val _query = MutableStateFlow(initialQuery)
    val query: StateFlow<String> = _query.asStateFlow()

    private val _submittedQuery = MutableStateFlow(initialQuery.trim())
    val submittedQuery: StateFlow<String> = _submittedQuery.asStateFlow()

    private val _hasSubmitted = MutableStateFlow(initialQuery.isNotBlank())
    val hasSubmitted: StateFlow<Boolean> = _hasSubmitted.asStateFlow()

    private val _filter = MutableStateFlow(SearchFilterState(target = initialTarget))
    val filter: StateFlow<SearchFilterState> = _filter.asStateFlow()

    private val _hotTags = MutableStateFlow<List<String>>(emptyList())
    val hotTags: StateFlow<List<String>> = _hotTags.asStateFlow()

    private val _directAlbumEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val directAlbumEvent: SharedFlow<String> = _directAlbumEvent.asSharedFlow()

    val searchHistory: StateFlow<List<SearchHistoryRecord>> = searchHistoryRepository.history

    val isApiMode: StateFlow<Boolean> = clientManager.clientFlow
        .map { clientManager.isApiMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, clientManager.isApiMode)

    val downloadedAlbumIds: StateFlow<Set<String>> = offlineDownloadManager.offlineAlbums
        .map { list -> list.mapTo(HashSet()) { it.album.albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val directAlbumIdCandidate: StateFlow<String?> = _query
        .map { SearchQueryParser.extractDirectAlbumId(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchQueryParser.extractDirectAlbumId(initialQuery))

    private var filterDebounceJob: Job? = null

    val resultsController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val q = _submittedQuery.value
        val f = _filter.value
        val res = clientManager.currentClient().search(
            searchQuery = q,
            page = page,
            target = f.target,
            orderBy = f.orderBy,
            time = f.timeRange,
            category = f.category,
            subCategory = f.subCategory,
            year = f.year,
            month = f.month,
            forceRefresh = forceRefresh,
        )
        if (page == 1 && res.isSingleAlbum && res.singleAlbum != null) {
            _directAlbumEvent.tryEmit(res.singleAlbum.albumId)
        }
        PagedPageResult(
            items = res.items,
            hasMore = page < res.pageCount,
            total = res.total,
        )
    }

    init {
        loadHotTags()
        if (initialQuery.isNotBlank()) {
            submitSearch(initialQuery)
        }
    }

    private fun loadHotTags() {
        viewModelScope.launch {
            val tags = runCatching { clientManager.currentClient().getHotTags() }
                .getOrDefault(emptyList())
            _hotTags.value = tags
        }
    }

    fun onQueryChanged(newQuery: String) {
        _query.value = newQuery
        if (newQuery.isBlank()) {
            _hasSubmitted.value = false
        }
    }

    fun appendSyntaxToken(token: String) {
        val current = _query.value.trimEnd()
        _query.value = if (current.isEmpty()) token else "$current $token"
    }

    fun submitSearch(rawQuery: String = _query.value) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return
        _query.value = trimmed
        _submittedQuery.value = trimmed
        _hasSubmitted.value = true
        viewModelScope.launch {
            searchHistoryRepository.add(trimmed, _filter.value.target.name)
        }
        resultsController.resetAndLoad()
    }

    fun updateFilter(
        target: JmSearchTarget? = null,
        orderBy: JmOrderBy? = null,
        timeRange: JmTimeRange? = null,
        category: JmCategory? = null,
        subCategory: String? = _filter.value.subCategory,
    ) {
        val cur = _filter.value
        val next = cur.copy(
            target = target ?: cur.target,
            orderBy = orderBy ?: cur.orderBy,
            timeRange = timeRange ?: cur.timeRange,
            category = category ?: cur.category,
            subCategory = subCategory,
        )
        applyFilter(next)
    }

    fun updateDateFilter(year: Int?, month: Int?) {
        val cur = _filter.value
        val resolvedMonth = if (year == null) null else month
        val next = cur.copy(year = year, month = resolvedMonth)
        applyFilter(next)
    }

    private fun applyFilter(next: SearchFilterState) {
        if (next != _filter.value) {
            _filter.value = next
            if (_hasSubmitted.value && _submittedQuery.value.isNotBlank()) {
                filterDebounceJob?.cancel()
                filterDebounceJob = viewModelScope.launch {
                    delay(FILTER_DEBOUNCE_MS)
                    resultsController.resetAndLoad()
                }
            }
        }
    }

    companion object {
        private const val FILTER_DEBOUNCE_MS = 150L
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch {
            searchHistoryRepository.delete(query)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            searchHistoryRepository.clearAll()
        }
    }
}
