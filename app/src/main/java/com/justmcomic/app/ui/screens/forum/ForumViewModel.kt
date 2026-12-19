package com.justmcomic.app.ui.screens.forum

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmComment
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ForumViewModel(
    private val clientManager: JmClientManager,
    private val authSessionRepository: AuthSessionRepository,
) : ViewModel() {

    private val _replyTarget = MutableStateFlow<JmComment?>(null)
    val replyTarget: StateFlow<JmComment?> = _replyTarget.asStateFlow()

    private val _replyDraft = MutableStateFlow("")
    val replyDraft: StateFlow<String> = _replyDraft.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    private val _requireLoginEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val requireLoginEvent: SharedFlow<Unit> = _requireLoginEvent.asSharedFlow()

    val controller = PagedListController<JmComment>(
        scope = viewModelScope,
        startPageProvider = { 1 },
        itemKey = { it.commentId },
        onError = clientManager::handleAuthExceptionIfNeeded,
    ) { page, _ ->
        val res = clientManager.currentClient().forumComments(page = page)
        val hasMore = res.pageCount?.let { page < it } ?: res.comments.isNotEmpty()
        PagedPageResult(
            items = res.comments,
            hasMore = hasMore,
            total = res.total,
        )
    }

    init {
        controller.ensureLoaded()
    }

    fun startReply(comment: JmComment) {
        if (comment.albumId.isNullOrBlank()) {
            _toastEvent.tryEmit("该条评论未关联漫画 ID，暂不支持直接回复")
            return
        }
        _replyTarget.value = comment
    }

    fun clearReply() {
        _replyTarget.value = null
        _replyDraft.value = ""
    }

    fun onReplyDraftChange(text: String) {
        _replyDraft.value = text
    }

    fun submitReply() {
        val target = _replyTarget.value ?: return
        val albumId = target.albumId ?: return
        val content = _replyDraft.value.trim()
        if (content.isEmpty() || _isSubmitting.value) return

        val session = authSessionRepository.current
        if (session == null || session.isExpired) {
            _requireLoginEvent.tryEmit(Unit)
            return
        }

        _isSubmitting.value = true
        viewModelScope.launch {
            try {
                val res = clientManager.currentClient().postComment(
                    albumOrPhotoId = albumId,
                    comment = content,
                    commentId = target.commentId,
                )
                _isSubmitting.value = false
                _replyDraft.value = ""
                _replyTarget.value = null
                _toastEvent.tryEmit(res.message.ifBlank { "回复成功" })
                controller.refresh()
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _isSubmitting.value = false
                if (t is JmAuthExpiredException) {
                    _requireLoginEvent.tryEmit(Unit)
                } else {
                    _toastEvent.tryEmit(t.message ?: "回复失败")
                }
            }
        }
    }
}
