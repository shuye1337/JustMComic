package com.justmcomic.app.ui.screens.promote

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.jm.JmAlbumSummary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class PromoteListViewModel(
    private val promoteId: String,
    private val clientManager: JmClientManager,
    offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    val downloadedAlbumIds: StateFlow<Set<String>> = offlineDownloadManager.offlineAlbums
        .map { list -> list.mapTo(HashSet()) { it.album.albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val controller = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { if (clientManager.isApiMode) 0 else 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, forceRefresh ->
        val res = clientManager.currentClient().getPromoteList(promoteId, page, forceRefresh = forceRefresh)
        val zeroBased = clientManager.isApiMode
        val hasMore = if (zeroBased) {
            (res.pageNumber + 1) < res.pageCount || (res.total <= res.items.size && res.items.size >= res.pageSize)
        } else {
            res.pageNumber < res.pageCount || (res.total <= res.items.size && res.items.size >= res.pageSize)
        }
        PagedPageResult(
            items = res.items,
            hasMore = hasMore,
            total = res.total,
        )
    }

    init {
        controller.ensureLoaded()
    }
}
