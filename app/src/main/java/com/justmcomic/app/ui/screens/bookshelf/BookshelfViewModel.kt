package com.justmcomic.app.ui.screens.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.model.DownloadTaskState
import com.justmcomic.app.data.model.OfflineAlbumRecord
import com.justmcomic.app.data.model.OfflineAlbumWithChapters
import com.justmcomic.app.data.model.OfflineChapterRecord
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.data.model.UserSession
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.jm.JmAlbumSummary
import com.justmcomic.jm.JmFavoriteFolder
import com.justmcomic.jm.JmFavoriteOrderBy
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class BookshelfTab(val title: String) {
    FAVORITES("收藏"),
    TRACKING("追更"),
    HISTORY("历史"),
    OFFLINE("离线"),
}

class BookshelfViewModel(
    private val clientManager: JmClientManager,
    private val authSessionRepository: AuthSessionRepository,
    private val readingHistoryRepository: ReadingHistoryRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    val session: StateFlow<UserSession?> = authSessionRepository.session
    val readingHistory: StateFlow<List<ReadingHistoryRecord>> = readingHistoryRepository.history
    val offlineAlbums: StateFlow<List<OfflineAlbumWithChapters>> = offlineDownloadManager.offlineAlbums
    val downloadTasks: StateFlow<Map<String, DownloadTaskState>> = offlineDownloadManager.tasks

    private val _selectedFolderId = MutableStateFlow("0")
    val selectedFolderId: StateFlow<String> = _selectedFolderId.asStateFlow()

    private val _favoriteOrder = MutableStateFlow(JmFavoriteOrderBy.FAVORITE_TIME)
    val favoriteOrder: StateFlow<JmFavoriteOrderBy> = _favoriteOrder.asStateFlow()

    private val _folders = MutableStateFlow<List<JmFavoriteFolder>>(emptyList())
    val folders: StateFlow<List<JmFavoriteFolder>> = _folders.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    val favoritesController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, _ ->
        val user = authSessionRepository.current
            ?: throw IllegalStateException("请先登录账号")
        val res = clientManager.currentClient().favoriteFolder(
            page = page,
            orderBy = _favoriteOrder.value,
            folderId = _selectedFolderId.value,
            username = user.username,
        )
        if (page == 1) {
            _folders.value = res.folders
        }
        PagedPageResult(
            items = res.items,
            hasMore = page < res.pageCount,
            total = res.total,
        )
    }

    val trackingController = PagedListController<JmAlbumSummary>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.id },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, _ ->
        val user = authSessionRepository.current
            ?: throw IllegalStateException("请先登录账号")
        val res = clientManager.currentClient().albumTracking(
            page = page,
            username = user.username,
        )
        PagedPageResult(
            items = res.items,
            hasMore = page < res.pageCount,
            total = res.total,
        )
    }

    init {
        viewModelScope.launch {
            authSessionRepository.session.collect { sess ->
                if (sess != null && !sess.isExpired) {
                    favoritesController.ensureLoaded()
                }
            }
        }
    }

    fun onTabSelected(tab: BookshelfTab) {
        val sess = authSessionRepository.current
        if (sess != null && !sess.isExpired) {
            when (tab) {
                BookshelfTab.FAVORITES -> favoritesController.ensureLoaded()
                BookshelfTab.TRACKING -> trackingController.ensureLoaded()
                else -> Unit
            }
        }
    }

    fun selectFolder(folderId: String) {
        if (_selectedFolderId.value != folderId) {
            _selectedFolderId.value = folderId
            favoritesController.resetAndLoad()
        }
    }

    fun selectFavoriteOrder(orderBy: JmFavoriteOrderBy) {
        if (_favoriteOrder.value != orderBy) {
            _favoriteOrder.value = orderBy
            favoritesController.resetAndLoad()
        }
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        val user = authSessionRepository.current ?: return
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                clientManager.currentClient().createFavoriteFolder(trimmed, user.username)
                _toastEvent.tryEmit("已创建收藏夹「$trimmed」")
                favoritesController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "创建失败")
            }
        }
    }

    fun renameFolder(folder: JmFavoriteFolder, newName: String) {
        val trimmed = newName.trim()
        val user = authSessionRepository.current ?: return
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                clientManager.currentClient().renameFavoriteFolder(folder.fid, trimmed, user.username)
                _toastEvent.tryEmit("已重命名为「$trimmed」")
                favoritesController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "重命名失败")
            }
        }
    }

    fun deleteFolder(folder: JmFavoriteFolder) {
        val user = authSessionRepository.current ?: return
        viewModelScope.launch {
            try {
                clientManager.currentClient().deleteFavoriteFolder(folder.fid, user.username)
                if (_selectedFolderId.value == folder.fid) {
                    _selectedFolderId.value = "0"
                }
                _toastEvent.tryEmit("已删除收藏夹「${folder.name}」")
                favoritesController.resetAndLoad()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "删除失败（请先清空目录内本子）")
            }
        }
    }

    fun moveFavoriteAlbum(albumId: String, targetFolder: JmFavoriteFolder) {
        val user = authSessionRepository.current ?: return
        viewModelScope.launch {
            try {
                clientManager.currentClient().moveFavoriteAlbum(albumId, targetFolder.fid, user.username)
                _toastEvent.tryEmit("已移入「${targetFolder.name}」")
                favoritesController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "移动失败")
            }
        }
    }

    fun removeFavoriteAlbum(albumId: String) {
        viewModelScope.launch {
            try {
                clientManager.currentClient().deleteFavoriteAlbum(albumId, _selectedFolderId.value)
                _toastEvent.tryEmit("已取消收藏")
                favoritesController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "取消收藏失败")
            }
        }
    }

    fun deleteHistoryItem(albumId: String) {
        viewModelScope.launch { readingHistoryRepository.delete(albumId) }
    }

    fun clearHistory() {
        viewModelScope.launch { readingHistoryRepository.clearAll() }
    }

    fun pauseDownload(photoId: String) = offlineDownloadManager.pauseChapter(photoId)

    fun resumeDownload(album: OfflineAlbumRecord, chapter: OfflineChapterRecord) =
        offlineDownloadManager.resumeChapter(album, chapter)

    fun deleteOfflineChapter(albumId: String, photoId: String) =
        offlineDownloadManager.deleteChapter(albumId, photoId)

    fun deleteOfflineAlbum(albumId: String) = offlineDownloadManager.deleteAlbum(albumId)
}
