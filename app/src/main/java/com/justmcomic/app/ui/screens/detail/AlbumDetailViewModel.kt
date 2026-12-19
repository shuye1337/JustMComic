package com.justmcomic.app.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.model.DownloadTaskState
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmAlbumDetail
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmComment
import com.justmcomic.jm.JmEpisode
import com.justmcomic.jm.JmFavoriteFolder
import kotlinx.coroutines.CancellationException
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

data class AlbumDetailUiState(
    val albumId: String = "",
    val previewTitle: String = "",
    val previewAuthor: String = "",
    val album: JmAlbumDetail? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isOfflineFallback: Boolean = false,
    val error: UiErrorInfo? = null,
    val isFavoriteBusy: Boolean = false,
    val isLikeBusy: Boolean = false,
    val isTracked: Boolean? = null,
    val isTrackingBusy: Boolean = false,
    val folders: List<JmFavoriteFolder> = emptyList(),
    val isLoadingFolders: Boolean = false,
)

class AlbumDetailViewModel(
    private val albumId: String,
    previewTitle: String = "",
    previewAuthor: String = "",
    private val clientManager: JmClientManager,
    private val authSessionRepository: AuthSessionRepository,
    readingHistoryRepository: ReadingHistoryRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
) : ViewModel() {

    private val _state = MutableStateFlow(
        AlbumDetailUiState(
            albumId = albumId,
            previewTitle = previewTitle,
            previewAuthor = previewAuthor,
        )
    )
    val state: StateFlow<AlbumDetailUiState> = _state.asStateFlow()

    private val _commentDraft = MutableStateFlow("")
    val commentDraft: StateFlow<String> = _commentDraft.asStateFlow()

    private val _replyTarget = MutableStateFlow<JmComment?>(null)
    val replyTarget: StateFlow<JmComment?> = _replyTarget.asStateFlow()

    private val _isSpoilerDraft = MutableStateFlow(false)
    val isSpoilerDraft: StateFlow<Boolean> = _isSpoilerDraft.asStateFlow()

    private val _isSubmittingComment = MutableStateFlow(false)
    val isSubmittingComment: StateFlow<Boolean> = _isSubmittingComment.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val _requireLoginEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val requireLoginEvent: SharedFlow<Unit> = _requireLoginEvent.asSharedFlow()

    val isApiMode: Boolean get() = clientManager.isApiMode

    val readingHistory: StateFlow<ReadingHistoryRecord?> = readingHistoryRepository.history
        .map { list -> list.firstOrNull { it.albumId == albumId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), readingHistoryRepository.findByAlbumId(albumId))

    val downloadedPhotoIds: StateFlow<Set<String>> = offlineDownloadManager.offlineAlbums
        .map { albums ->
            albums.firstOrNull { it.album.albumId == albumId }
                ?.chapters
                ?.filter { it.status == com.justmcomic.app.data.model.DownloadStatus.COMPLETED }
                ?.mapTo(HashSet()) { it.photoId }
                ?: emptySet()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val downloadTasks: StateFlow<Map<String, DownloadTaskState>> = offlineDownloadManager.tasks

    val commentsController = PagedListController<JmComment>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.commentId },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, _ ->
        val res = clientManager.currentClient().albumComments(
            jmId = albumId,
            page = page,
            needTotal = page == 1,
        )
        val hasMore = res.pageCount?.let { page < it } ?: res.comments.isNotEmpty()
        PagedPageResult(
            items = res.comments,
            hasMore = hasMore,
            total = res.total,
        )
    }

    init {
        loadAlbum(showRefreshing = false)
        commentsController.ensureLoaded()
    }

    fun loadAlbum(showRefreshing: Boolean = true) {
        val current = _state.value
        _state.value = current.copy(
            isLoading = current.album == null,
            isRefreshing = showRefreshing && current.album != null,
            error = null,
        )
        viewModelScope.launch {
            try {
                val detail = clientManager.currentClient().getAlbumDetail(
                    albumId = albumId,
                    forceRefresh = showRefreshing,
                )
                _state.value = _state.value.copy(
                    album = detail,
                    isLoading = false,
                    isRefreshing = false,
                    isOfflineFallback = false,
                    error = null,
                )
                refreshTrackingState()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                val offline = offlineDownloadManager.offlineAlbums.value.firstOrNull {
                    it.album.albumId == albumId
                }
                if (offline != null && _state.value.album == null) {
                    val synthetic = JmAlbumDetail(
                        albumId = offline.album.albumId,
                        scrambleId = offline.chapters.firstOrNull()?.scrambleId.orEmpty(),
                        name = offline.album.title,
                        episodeList = offline.chapters.map {
                            JmEpisode(photoId = it.photoId, sort = it.sortOrder, title = it.title)
                        },
                        pageCount = offline.chapters.sumOf { it.pageCount },
                        pubDate = "",
                        updateDate = "",
                        likes = "-",
                        views = "-",
                        commentCount = 0,
                        works = emptyList(),
                        actors = emptyList(),
                        authors = listOf(offline.album.author),
                        tags = offline.album.tags,
                        description = offline.album.description,
                    )
                    _state.value = _state.value.copy(
                        album = synthetic,
                        isLoading = false,
                        isRefreshing = false,
                        isOfflineFallback = true,
                        error = null,
                    )
                } else {
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (_state.value.album == null) JmErrorMapper.map(t) else null,
                    )
                    if (_state.value.album != null) {
                        _toastEvent.tryEmit(JmErrorMapper.map(t).message)
                    }
                }
            }
        }
    }

    fun toggleFavorite() {
        val album = _state.value.album ?: return
        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _requireLoginEvent.tryEmit(Unit)
            return
        }
        if (_state.value.isFavoriteBusy) return
        _state.value = _state.value.copy(isFavoriteBusy = true)
        viewModelScope.launch {
            try {
                val client = clientManager.currentClient()
                if (album.isFavorite) {
                    client.deleteFavoriteAlbum(album.albumId)
                    _state.value = _state.value.copy(
                        album = album.copy(isFavorite = false),
                        isFavoriteBusy = false,
                    )
                    _toastEvent.tryEmit("已取消收藏")
                } else {
                    client.addFavoriteAlbum(album.albumId)
                    _state.value = _state.value.copy(
                        album = album.copy(isFavorite = true),
                        isFavoriteBusy = false,
                    )
                    _toastEvent.tryEmit("已加入收藏")
                }
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(isFavoriteBusy = false)
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "收藏操作失败")
                }
            }
        }
    }

    fun loadFavoriteFolders() {
        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _requireLoginEvent.tryEmit(Unit)
            return
        }
        _state.value = _state.value.copy(isLoadingFolders = true)
        viewModelScope.launch {
            try {
                val page = clientManager.currentClient().favoriteFolder(
                    page = 1,
                    username = session.username,
                )
                _state.value = _state.value.copy(
                    folders = page.folders,
                    isLoadingFolders = false,
                )
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(isLoadingFolders = false)
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "获取收藏夹失败")
                }
            }
        }
    }

    fun moveToFolder(folder: JmFavoriteFolder) {
        val album = _state.value.album ?: return
        val session = authSessionRepository.current ?: return
        viewModelScope.launch {
            try {
                val client = clientManager.currentClient()
                if (!album.isFavorite) {
                    client.addFavoriteAlbum(album.albumId, folderId = folder.fid)
                } else {
                    client.moveFavoriteAlbum(album.albumId, folder.fid, username = session.username)
                }
                _state.value = _state.value.copy(album = album.copy(isFavorite = true))
                _toastEvent.tryEmit("已移动到「${folder.name}」")
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _toastEvent.tryEmit(t.message ?: "移动收藏夹失败")
            }
        }
    }

    fun likeAlbum() {
        val album = _state.value.album ?: return
        if (_state.value.isLikeBusy) return
        _state.value = _state.value.copy(isLikeBusy = true)
        viewModelScope.launch {
            try {
                val res = clientManager.currentClient().likeAlbum(album.albumId)
                _state.value = _state.value.copy(
                    album = album.copy(
                        liked = if (res.success) true else album.liked,
                        likes = res.likes ?: album.likes,
                    ),
                    isLikeBusy = false,
                )
                _toastEvent.tryEmit(res.message.ifBlank { "点赞成功" })
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(isLikeBusy = false)
                _toastEvent.tryEmit(t.message ?: "点赞失败")
            }
        }
    }

    fun downloadChapters(episodes: List<JmEpisode>) {
        val album = _state.value.album ?: return
        offlineDownloadManager.enqueueChapters(album, episodes)
        _toastEvent.tryEmit("已加入下载队列 (${episodes.size} 话)")
    }

    fun onCommentDraftChange(text: String) {
        _commentDraft.value = text
    }

    fun setReplyTarget(comment: JmComment?) {
        _replyTarget.value = comment
    }

    fun setSpoilerDraft(isSpoiler: Boolean) {
        _isSpoilerDraft.value = isSpoiler
    }

    fun submitComment() {
        val content = _commentDraft.value.trim()
        if (content.isEmpty() || _isSubmittingComment.value) return
        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _requireLoginEvent.tryEmit(Unit)
            return
        }
        _isSubmittingComment.value = true
        viewModelScope.launch {
            try {
                val res = clientManager.currentClient().postComment(
                    albumOrPhotoId = albumId,
                    comment = content,
                    commentId = _replyTarget.value?.commentId,
                    isSpoiler = _isSpoilerDraft.value,
                )
                _commentDraft.value = ""
                _replyTarget.value = null
                _isSpoilerDraft.value = false
                _isSubmittingComment.value = false
                _toastEvent.tryEmit(res.message.ifBlank { "评论发表成功" })
                commentsController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _isSubmittingComment.value = false
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "评论发表失败")
                }
            }
        }
    }

    private fun refreshTrackingState() {
        val session = authSessionRepository.current
        if (!clientManager.isApiMode || session == null || session.isExpired) return
        viewModelScope.launch {
            runCatching { clientManager.currentClient().isAlbumTracked(albumId) }
                .onSuccess { tracked ->
                    _state.value = _state.value.copy(isTracked = tracked)
                }
        }
    }

    fun toggleTracking() {
        if (!clientManager.isApiMode) {
            _toastEvent.tryEmit("追更操作仅移动端 API 模式支持")
            return
        }
        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _requireLoginEvent.tryEmit(Unit)
            return
        }
        if (_state.value.isTrackingBusy) return
        val currentTracked = _state.value.isTracked == true
        _state.value = _state.value.copy(isTrackingBusy = true)
        viewModelScope.launch {
            try {
                clientManager.currentClient().toggleAlbumTracking(albumId)
                val nextTracked = !currentTracked
                _state.value = _state.value.copy(
                    isTracked = nextTracked,
                    isTrackingBusy = false,
                )
                _toastEvent.tryEmit(if (nextTracked) "已加入追更" else "已取消追更")
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(isTrackingBusy = false)
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "追更操作失败")
                }
            }
        }
    }

    fun canDeleteComment(comment: JmComment): Boolean {
        if (!clientManager.isApiMode) return false
        val session = authSessionRepository.current ?: return false
        if (session.isExpired) return false
        val uidMatch = !session.uid.isNullOrBlank() && comment.userId == session.uid
        val nameMatch = session.username.isNotBlank() &&
            (comment.username == session.username || comment.nickname == session.username)
        return uidMatch || nameMatch
    }

    fun deleteComment(comment: JmComment) {
        if (!canDeleteComment(comment)) return
        viewModelScope.launch {
            try {
                clientManager.currentClient().deleteComment(
                    commentId = comment.commentId,
                    albumId = albumId,
                )
                _toastEvent.tryEmit("评论已删除")
                commentsController.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "删除评论失败")
                }
            }
        }
    }
}
