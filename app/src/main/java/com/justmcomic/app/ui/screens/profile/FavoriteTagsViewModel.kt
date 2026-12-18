package com.justmcomic.app.ui.screens.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmAuthExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class FavoriteTagsUiState(
    val tags: List<String> = emptyList(),
    val isLoading: Boolean = true,
    val isMutating: Boolean = false,
    val error: UiErrorInfo? = null,
)

class FavoriteTagsViewModel(
    private val clientManager: JmClientManager,
    private val authSessionRepository: AuthSessionRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(FavoriteTagsUiState())
    val state: StateFlow<FavoriteTagsUiState> = _state.asStateFlow()

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent: SharedFlow<String> = _toastEvent.asSharedFlow()

    val isApiMode: Boolean get() = clientManager.isApiMode

    init {
        loadTags()
    }

    fun loadTags() {
        val session = authSessionRepository.current
        if (!clientManager.isApiMode) {
            _state.value = FavoriteTagsUiState(
                isLoading = false,
                error = UiErrorInfo(
                    title = "当前为网页模式",
                    message = "收藏标签管理仅移动端 API 模式支持，可在网络设置中切换为 API 模式。",
                ),
            )
            return
        }
        if (session == null || session.isExpired) {
            _state.value = FavoriteTagsUiState(
                isLoading = false,
                error = UiErrorInfo(
                    title = if (session?.isExpired == true) "登录状态已过期" else "尚未登录账号",
                    message = "请先登录账号以管理云端收藏标签。",
                    isAuthExpired = true,
                ),
            )
            return
        }
        _state.value = _state.value.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val tags = clientManager.currentClient().getFavoriteTags()
                _state.value = FavoriteTagsUiState(tags = tags, isLoading = false, error = null)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = JmErrorMapper.map(t),
                )
            }
        }
    }

    fun addTag(rawTag: String) {
        val tag = rawTag.trim()
        if (tag.isEmpty() || _state.value.isMutating) return
        if (tag in _state.value.tags) {
            _toastEvent.tryEmit("标签「$tag」已在列表中")
            return
        }
        mutateTag(tag = tag, remove = false)
    }

    fun removeTag(tag: String) {
        if (_state.value.isMutating) return
        mutateTag(tag = tag, remove = true)
    }

    private fun mutateTag(tag: String, remove: Boolean) {
        _state.value = _state.value.copy(isMutating = true)
        viewModelScope.launch {
            try {
                clientManager.currentClient().updateFavoriteTags(listOf(tag), remove = remove)
                val updated = if (remove) {
                    _state.value.tags.filterNot { it == tag }
                } else {
                    (_state.value.tags + tag).distinct()
                }
                _state.value = _state.value.copy(tags = updated, isMutating = false)
                _toastEvent.tryEmit(if (remove) "已移除标签「$tag」" else "已收藏标签「$tag」")
            } catch (t: Throwable) {
                clientManager.handleAuthExceptionIfNeeded(t)
                _state.value = _state.value.copy(isMutating = false)
                if (t is JmAuthExpiredException) {
                    _toastEvent.tryEmit("登录态已过期，请重新登录")
                } else {
                    _toastEvent.tryEmit(t.message ?: "操作失败")
                }
            }
        }
    }
}
