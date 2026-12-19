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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SearchContentMode {
    COMIC,
    NOVEL,
}

data class SearchFilterState(
    val target: JmSearchTarget = JmSearchTarget.SITE,
    val orderBy: JmOrderBy = JmOrderBy.LATEST,
    val timeRange: JmTimeRange = JmTimeRange.ALL,
    val category: JmCategory = JmCategory.ALL,
    val subCategory: String? = null,
    val year: Int? = null,
    val month: Int? = null,
) {
    val hasActiveComicFilters: Boolean
        get() = target != JmSearchTarget.SITE ||
            orderBy != JmOrderBy.LATEST ||
            timeRange != JmTimeRange.ALL ||
            category != JmCategory.ALL ||
            !subCategory.isNullOrBlank() ||
            year != null ||
            month != null

    val hasActiveNovelFilters: Boolean
        get() = orderBy != JmOrderBy.LATEST || timeRange != JmTimeRange.ALL

    fun activeComicFilterCount(): Int {
        var count = 0
        if (target != JmSearchTarget.SITE) count++
        if (orderBy != JmOrderBy.LATEST) count++
        if (timeRange != JmTimeRange.ALL) count++
        if (category != JmCategory.ALL) count++
        if (!subCategory.isNullOrBlank()) count++
        if (year != null) count++
        return count
    }

    fun activeNovelFilterCount(): Int {
        var count = 0
        if (orderBy != JmOrderBy.LATEST) count++
        if (timeRange != JmTimeRange.ALL) count++
        return count
    }
}

class SearchViewModel(
    initialQuery: String,
    initialTarget: JmSearchTarget,
    initialMode: SearchContentMode = SearchContentMode.COMIC,
    private val clientManager: JmClientManager,
    private val searchHistoryRepository: SearchHistoryRepository,
    offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    private val _mode = MutableStateFlow(initialMode)
    val mode: StateFlow<SearchContentMode> = _mode.asStateFlow()

    private val _query = MutableStateFlow(initialQuery)
    val query: StateFlow<String> = _query.asStateFlow()

    private val _submittedQuery = MutableStateFlow(initialQuery.trim())
    val submittedQuery: StateFlow<String> = _submittedQuery.asStateFlow()

    private val _hasSubmitted = MutableStateFlow(initialQuery.isNotBlank())
    val hasSubmitted: StateFlow<Boolean> = _hasSubmitted.asStateFlow()

    private val _browsingNovels = MutableStateFlow(false)
    val browsingNovels: StateFlow<Boolean> = _browsingNovels.asStateFlow()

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

    val directAlbumIdCandidate: StateFlow<String?> = combine(_query, _mode) { q, mode ->
        if (mode == SearchContentMode.COMIC) SearchQueryParser.extractDirectAlbumId(q) else null
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        if (initialMode == SearchContentMode.COMIC) SearchQueryParser.extractDirectAlbumId(initialQuery) else null,
    )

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

    val novelResultsController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { _, forceRefresh ->
        val q = _submittedQuery.value
        val f = _filter.value
        val res = if (q.isNotBlank()) {
            clientManager.currentClient().searchNovels(
                searchQuery = q,
                forceRefresh = forceRefresh,
            )
        } else {
            val novelOrder = normalizeNovelOrder(f.orderBy)
            clientManager.currentClient().getNovels(
                orderBy = novelOrder,
                time = f.timeRange,
                forceRefresh = forceRefresh,
            )
        }
        PagedPageResult(
            items = res.items,
            hasMore = false,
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

    fun onModeChanged(newMode: SearchContentMode) {
        if (_mode.value == newMode) return
        _mode.value = newMode
        if (newMode == SearchContentMode.NOVEL) {
            val curOrder = _filter.value.orderBy
            val normalizedOrder = normalizeNovelOrder(curOrder)
            if (normalizedOrder != curOrder) {
                _filter.value = _filter.value.copy(orderBy = normalizedOrder)
            }
            if (_hasSubmitted.value && _submittedQuery.value.isNotBlank()) {
                novelResultsController.resetAndLoad()
            }
        } else {
            _browsingNovels.value = false
            if (_hasSubmitted.value && _submittedQuery.value.isNotBlank()) {
                resultsController.resetAndLoad()
            }
        }
    }

    fun onQueryChanged(newQuery: String) {
        _query.value = newQuery
        if (newQuery.isBlank()) {
            _hasSubmitted.value = false
            _submittedQuery.value = ""
            if (_mode.value == SearchContentMode.COMIC) {
                _browsingNovels.value = false
            }
        }
    }

    fun submitSearch(rawQuery: String = _query.value) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return
        _query.value = trimmed
        _submittedQuery.value = trimmed
        _hasSubmitted.value = true
        _browsingNovels.value = false
        val historyTag = if (_mode.value == SearchContentMode.NOVEL) {
            NOVEL_HISTORY_TARGET
        } else {
            _filter.value.target.name
        }
        viewModelScope.launch {
            searchHistoryRepository.add(trimmed, historyTag)
        }
        if (_mode.value == SearchContentMode.NOVEL) {
            novelResultsController.resetAndLoad()
        } else {
            resultsController.resetAndLoad()
        }
    }

    fun submitHistoryRecord(record: SearchHistoryRecord) {
        if (record.targetName == NOVEL_HISTORY_TARGET) {
            _mode.value = SearchContentMode.NOVEL
        } else {
            _mode.value = SearchContentMode.COMIC
            val parsedTarget = runCatching { JmSearchTarget.valueOf(record.targetName) }.getOrNull()
            if (parsedTarget != null) {
                _filter.value = _filter.value.copy(target = parsedTarget)
            }
        }
        submitSearch(record.query)
    }

    fun browseAllNovels() {
        _mode.value = SearchContentMode.NOVEL
        _query.value = ""
        _submittedQuery.value = ""
        _hasSubmitted.value = false
        _browsingNovels.value = true
        novelResultsController.resetAndLoad()
    }

    fun resetFilters() {
        val next = SearchFilterState()
        if (next != _filter.value) {
            _filter.value = next
            triggerRefetchIfActive()
        }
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
            triggerRefetchIfActive()
        }
    }

    private fun triggerRefetchIfActive() {
        val shouldReloadComic = _mode.value == SearchContentMode.COMIC &&
            _hasSubmitted.value && _submittedQuery.value.isNotBlank()
        val shouldReloadNovelList = _mode.value == SearchContentMode.NOVEL &&
            _browsingNovels.value && !_hasSubmitted.value
        if (!shouldReloadComic && !shouldReloadNovelList) return

        filterDebounceJob?.cancel()
        filterDebounceJob = viewModelScope.launch {
            delay(FILTER_DEBOUNCE_MS)
            if (_mode.value == SearchContentMode.NOVEL) {
                novelResultsController.resetAndLoad()
            } else {
                resultsController.resetAndLoad()
            }
        }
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

    companion object {
        private const val FILTER_DEBOUNCE_MS = 150L
        const val NOVEL_HISTORY_TARGET = "NOVEL"

        val novelOrderOptions: List<JmOrderBy> = listOf(
            JmOrderBy.LATEST,
            JmOrderBy.VIEW,
            JmOrderBy.PICTURE,
            JmOrderBy.LIKE,
        )

        private fun normalizeNovelOrder(order: JmOrderBy): JmOrderBy =
            if (order in novelOrderOptions) order else JmOrderBy.LATEST
    }
}
