package com.justmcomic.app.ui.screens.novel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmNovelDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class NovelDetailUiState(
    val novelId: String,
    val previewTitle: String = "",
    val previewAuthor: String = "",
    val previewCover: String = "",
    val detail: JmNovelDetail? = null,
    val isLoading: Boolean = true,
    val error: UiErrorInfo? = null,
    val reverseChapters: Boolean = false,
)

class NovelDetailViewModel(
    private val novelId: String,
    previewTitle: String,
    previewAuthor: String,
    previewCover: String,
    private val clientManager: JmClientManager,
) : ViewModel() {

    private val _state = MutableStateFlow(
        NovelDetailUiState(
            novelId = novelId,
            previewTitle = previewTitle,
            previewAuthor = previewAuthor,
            previewCover = previewCover,
            isLoading = true,
        )
    )
    val state: StateFlow<NovelDetailUiState> = _state.asStateFlow()

    init {
        loadDetail()
    }

    fun loadDetail() {
        _state.value = _state.value.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val detail = clientManager.currentClient().getNovelDetail(novelId)
                _state.value = _state.value.copy(
                    detail = detail,
                    isLoading = false,
                    error = null,
                )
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

    fun toggleChapterOrder() {
        _state.value = _state.value.copy(reverseChapters = !_state.value.reverseChapters)
    }
}
