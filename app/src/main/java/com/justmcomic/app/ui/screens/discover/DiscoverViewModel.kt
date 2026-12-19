package com.justmcomic.app.ui.screens.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.ui.common.JmDisplayLabels
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.app.ui.common.PagedUiState
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmHomePage
import com.justmcomic.jm.JmOrderBy
import com.justmcomic.jm.JmPromoteListPage
import com.justmcomic.jm.JmSerializationType
import com.justmcomic.jm.JmTimeRange
import com.justmcomic.jm.JmWeekInfo
import com.justmcomic.jm.JmWeekType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class DiscoverSubTab(val title: String) {
    PROMOTE("推荐"),
    WEEK("每周必看"),
    RANKING("排行"),
    CATEGORY("分类"),
    SERIALIZATION("连载"),
    LATEST("最新"),
}

data class WeekFilterState(
    val info: JmWeekInfo? = null,
    val selectedCategoryId: String? = null,
    val selectedType: String = JmWeekType.MANGA.value,
    val isLoadingMeta: Boolean = false,
    val metaError: UiErrorInfo? = null,
)

enum class RankingPeriod(val title: String) {
    DAY("日榜"),
    WEEK("周榜"),
    MONTH("月榜"),
}

data class HomePromoteUiState(
    val homePage: JmHomePage? = null,
    val hotTags: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: UiErrorInfo? = null,
)

data class RankingFilterState(
    val period: RankingPeriod = RankingPeriod.WEEK,
    val category: JmCategory = JmCategory.ALL,
)

data class CategoryFilterState(
    val category: JmCategory = JmCategory.ALL,
    val subCategory: String? = null,
    val orderBy: JmOrderBy = JmOrderBy.LATEST,
    val timeRange: JmTimeRange = JmTimeRange.ALL,
)

data class SerializationFilterState(
    val day: Int = JmDisplayLabels.todaySerializationDay(),
    val type: JmSerializationType = JmSerializationType.ALL,
)

class DiscoverViewModel(
    private val clientManager: JmClientManager,
    offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    private val _homeState = MutableStateFlow(HomePromoteUiState())
    val homeState: StateFlow<HomePromoteUiState> = _homeState.asStateFlow()

    private val _rankingFilter = MutableStateFlow(RankingFilterState())
    val rankingFilter: StateFlow<RankingFilterState> = _rankingFilter.asStateFlow()

    private val _categoryFilter = MutableStateFlow(CategoryFilterState())
    val categoryFilter: StateFlow<CategoryFilterState> = _categoryFilter.asStateFlow()

    private val _serializationFilter = MutableStateFlow(SerializationFilterState())
    val serializationFilter: StateFlow<SerializationFilterState> = _serializationFilter.asStateFlow()

    private val _weekFilter = MutableStateFlow(WeekFilterState())
    val weekFilter: StateFlow<WeekFilterState> = _weekFilter.asStateFlow()

    val isApiMode: StateFlow<Boolean> = clientManager.clientFlow
        .map { clientManager.isApiMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, clientManager.isApiMode)

    val downloadedAlbumIds: StateFlow<Set<String>> = offlineDownloadManager.offlineAlbums
        .map { list -> list.mapTo(HashSet()) { it.album.albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val rankingController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val filter = _rankingFilter.value
        val client = clientManager.currentClient()
        val res = when (filter.period) {
            RankingPeriod.DAY -> client.dayRanking(page, filter.category, forceRefresh = forceRefresh)
            RankingPeriod.WEEK -> client.weekRanking(page, filter.category, forceRefresh = forceRefresh)
            RankingPeriod.MONTH -> client.monthRanking(page, filter.category, forceRefresh = forceRefresh)
        }
        PagedPageResult(
            items = res.items,
            hasMore = page < res.pageCount,
            total = res.total,
        )
    }

    val categoryController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val filter = _categoryFilter.value
        val res = clientManager.currentClient().categoriesFilter(
            page = page,
            time = filter.timeRange,
            category = filter.category,
            orderBy = filter.orderBy,
            subCategory = filter.subCategory,
            forceRefresh = forceRefresh,
        )
        PagedPageResult(
            items = res.items,
            hasMore = page < res.pageCount,
            total = res.total,
        )
    }

    val serializationController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val filter = _serializationFilter.value
        val res = clientManager.currentClient().getSerialization(
            type = filter.type,
            date = filter.day,
            page = page,
            forceRefresh = forceRefresh,
        )
        res.toPagedResult()
    }

    val latestController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { if (clientManager.isApiMode) 0 else 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val res = clientManager.currentClient().getLatestComics(page, forceRefresh = forceRefresh)
        res.toPagedResult()
    }

    val weekController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val wf = _weekFilter.value
        val res = clientManager.currentClient().weekFilter(
            categoryId = wf.selectedCategoryId,
            weekType = wf.selectedType,
            page = page,
            forceRefresh = forceRefresh,
        )
        PagedPageResult(
            items = res.items,
            hasMore = clientManager.isApiMode && page < res.pageCount,
            total = res.total,
        )
    }

    init {
        loadHome(showRefreshing = false)
    }

    fun onSubTabSelected(tab: DiscoverSubTab) {
        when (tab) {
            DiscoverSubTab.PROMOTE -> if (_homeState.value.homePage == null && !_homeState.value.isLoading) {
                loadHome(showRefreshing = false)
            }
            DiscoverSubTab.WEEK -> ensureWeekLoaded()
            DiscoverSubTab.RANKING -> rankingController.ensureLoaded()
            DiscoverSubTab.CATEGORY -> categoryController.ensureLoaded()
            DiscoverSubTab.SERIALIZATION -> serializationController.ensureLoaded()
            DiscoverSubTab.LATEST -> latestController.ensureLoaded()
        }
    }

    fun ensureWeekLoaded() {
        val current = _weekFilter.value
        if (current.info != null) {
            weekController.ensureLoaded()
            return
        }
        if (current.isLoadingMeta) return
        _weekFilter.value = current.copy(isLoadingMeta = true, metaError = null)
        viewModelScope.launch {
            try {
                val info = clientManager.currentClient().getWeek()
                val defaultCatId = info.categories.firstOrNull()?.id
                val defaultType = info.types.firstOrNull()?.id ?: JmWeekType.MANGA.value
                _weekFilter.value = WeekFilterState(
                    info = info,
                    selectedCategoryId = defaultCatId,
                    selectedType = defaultType,
                    isLoadingMeta = false,
                    metaError = null,
                )
                weekController.resetAndLoad()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _weekFilter.value = _weekFilter.value.copy(
                    isLoadingMeta = false,
                    metaError = JmErrorMapper.map(t),
                )
            }
        }
    }

    fun updateWeekFilter(categoryId: String? = null, weekType: String? = null) {
        val cur = _weekFilter.value
        val next = cur.copy(
            selectedCategoryId = categoryId ?: cur.selectedCategoryId,
            selectedType = weekType ?: cur.selectedType,
        )
        if (next != cur) {
            _weekFilter.value = next
            weekController.resetAndLoad()
        }
    }

    fun loadHome(showRefreshing: Boolean = true) {
        val current = _homeState.value
        _homeState.value = current.copy(
            isLoading = current.homePage == null,
            isRefreshing = showRefreshing && current.homePage != null,
            error = null,
        )
        viewModelScope.launch {
            try {
                val client = clientManager.currentClient()
                val (home, tags) = coroutineScope {
                    val homeDeferred = async { client.getHomePromote(forceRefresh = showRefreshing) }
                    val tagsDeferred = async { runCatching { client.getHotTags(forceRefresh = showRefreshing) }.getOrDefault(emptyList()) }
                    homeDeferred.await() to tagsDeferred.await()
                }
                clientManager.persistRoutes(client)
                val mergedTags = tags.ifEmpty { home.hotTags }
                val filteredHome = home.copy(
                    sections = home.sections.filterNot { it.type.equals("library", ignoreCase = true) },
                )
                _homeState.value = HomePromoteUiState(
                    homePage = filteredHome,
                    hotTags = mergedTags,
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _homeState.value = _homeState.value.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = if (_homeState.value.homePage == null) JmErrorMapper.map(t) else null,
                )
            }
        }
    }

    fun updateRankingFilter(period: RankingPeriod? = null, category: JmCategory? = null) {
        val cur = _rankingFilter.value
        val next = cur.copy(
            period = period ?: cur.period,
            category = category ?: cur.category,
        )
        if (next != cur) {
            _rankingFilter.value = next
            rankingController.resetAndLoad()
        }
    }

    fun updateCategoryFilter(
        category: JmCategory? = null,
        subCategory: String? = _categoryFilter.value.subCategory,
        orderBy: JmOrderBy? = null,
        timeRange: JmTimeRange? = null,
    ) {
        val cur = _categoryFilter.value
        val nextCat = category ?: cur.category
        val allowedSubs = JmDisplayLabels.subCategoriesFor(nextCat, clientManager.isApiMode)
        val resolvedSub = if (nextCat != cur.category && subCategory !in allowedSubs) {
            null
        } else {
            subCategory
        }
        val next = cur.copy(
            category = nextCat,
            subCategory = resolvedSub,
            orderBy = orderBy ?: cur.orderBy,
            timeRange = timeRange ?: cur.timeRange,
        )
        if (next != cur) {
            _categoryFilter.value = next
            categoryController.resetAndLoad()
        }
    }

    fun selectCategoryFromHome(slugOrId: String?) {
        val matched = JmCategory.entries.firstOrNull {
            it.value.equals(slugOrId, ignoreCase = true)
        } ?: JmCategory.ALL
        _categoryFilter.value = _categoryFilter.value.copy(category = matched)
        categoryController.resetAndLoad()
    }

    fun selectSerializationFromHome(dayRaw: String?) {
        val parsedDay = dayRaw?.toIntOrNull()?.takeIf { it in 0..7 }
            ?: JmDisplayLabels.todaySerializationDay()
        _serializationFilter.value = _serializationFilter.value.copy(day = parsedDay)
        serializationController.resetAndLoad()
    }

    fun updateSerializationFilter(day: Int? = null, type: JmSerializationType? = null) {
        val cur = _serializationFilter.value
        val next = cur.copy(
            day = day ?: cur.day,
            type = type ?: cur.type,
        )
        if (next != cur) {
            _serializationFilter.value = next
            serializationController.resetAndLoad()
        }
    }

    private fun JmPromoteListPage.toPagedResult(): PagedPageResult<JmAlbumSummary> {
        val zeroBased = clientManager.isApiMode
        val hasMore = if (zeroBased) {
            (pageNumber + 1) < pageCount || (total <= items.size && items.size >= pageSize)
        } else {
            pageNumber < pageCount || (total <= items.size && items.size >= pageSize)
        }
        return PagedPageResult(
            items = items,
            hasMore = hasMore,
            total = total,
        )
    }
}
