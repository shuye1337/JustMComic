package com.justmcomic.app.ui.common

import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PagedPageResult<T>(
    val items: List<T>,
    val hasMore: Boolean,
    val total: Int? = null,
)

data class PagedUiState<T>(
    val items: List<T> = emptyList(),
    val isInitialLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val nextPage: Int = 1,
    val total: Int? = null,
    val initialError: UiErrorInfo? = null,
    val loadMoreError: String? = null,
) {
    val isEmpty: Boolean get() = !isInitialLoading && initialError == null && items.isEmpty()
}

class PagedListController<T>(
    private val scope: CoroutineScope,
    private val startPageProvider: () -> Int = { 1 },
    private val itemKey: (T) -> String,
    private val onError: (Throwable) -> Unit = {},
    private val loader: suspend (page: Int, forceRefresh: Boolean) -> PagedPageResult<T>,
) {
    private val _state = MutableStateFlow(PagedUiState<T>())
    val state: StateFlow<PagedUiState<T>> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun ensureLoaded() {
        val cur = _state.value
        if (cur.items.isEmpty() && !cur.isInitialLoading && cur.initialError == null) {
            refresh(showRefreshing = false)
        }
    }

    fun refresh(showRefreshing: Boolean = true) {
        activeJob?.cancel()
        val firstPage = startPageProvider()
        val existingItems = _state.value.items
        val forceRefresh = showRefreshing || existingItems.isNotEmpty()
        _state.value = _state.value.copy(
            isInitialLoading = existingItems.isEmpty(),
            isRefreshing = showRefreshing && existingItems.isNotEmpty(),
            isLoadingMore = false,
            initialError = null,
            loadMoreError = null,
            nextPage = firstPage,
        )
        activeJob = scope.launch {
            try {
                val res = loader(firstPage, forceRefresh)
                _state.value = PagedUiState(
                    items = res.items.distinctBy(itemKey),
                    isInitialLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    hasMore = res.hasMore && res.items.isNotEmpty(),
                    nextPage = firstPage + 1,
                    total = res.total,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onError(t)
                val mapped = JmErrorMapper.map(t)
                _state.value = _state.value.copy(
                    isInitialLoading = false,
                    isRefreshing = false,
                    initialError = if (existingItems.isEmpty()) mapped else null,
                    loadMoreError = if (existingItems.isNotEmpty()) mapped.message else null,
                )
            }
        }
    }

    fun resetAndLoad(forceRefresh: Boolean = false) {
        activeJob?.cancel()
        val firstPage = startPageProvider()
        _state.value = PagedUiState(
            isInitialLoading = true,
            nextPage = firstPage,
        )
        activeJob = scope.launch {
            try {
                val res = loader(firstPage, forceRefresh)
                _state.value = PagedUiState(
                    items = res.items.distinctBy(itemKey),
                    isInitialLoading = false,
                    hasMore = res.hasMore && res.items.isNotEmpty(),
                    nextPage = firstPage + 1,
                    total = res.total,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onError(t)
                _state.value = PagedUiState(
                    isInitialLoading = false,
                    initialError = JmErrorMapper.map(t),
                    nextPage = firstPage,
                )
            }
        }
    }

    fun loadMore() {
        val cur = _state.value
        if (cur.isInitialLoading || cur.isRefreshing || cur.isLoadingMore || !cur.hasMore) return
        val pageToLoad = cur.nextPage
        _state.value = cur.copy(isLoadingMore = true, loadMoreError = null)
        activeJob = scope.launch {
            try {
                val res = loader(pageToLoad, false)
                val merged = (_state.value.items + res.items).distinctBy(itemKey)
                val addedNew = merged.size > _state.value.items.size
                _state.value = _state.value.copy(
                    items = merged,
                    isLoadingMore = false,
                    hasMore = res.hasMore && res.items.isNotEmpty() && addedNew,
                    nextPage = pageToLoad + 1,
                    total = res.total ?: _state.value.total,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onError(t)
                _state.value = _state.value.copy(
                    isLoadingMore = false,
                    loadMoreError = JmErrorMapper.map(t).message,
                )
            }
        }
    }
}
