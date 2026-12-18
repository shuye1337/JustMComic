package com.justmcomic.app.ui.screens.novel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmNovelChapter
import com.justmcomic.jm.JmNovelChapterContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class NovelReaderUiState(
    val novelId: String,
    val novelTitle: String,
    val currentNcid: String,
    val chapterTitle: String,
    val chapters: List<JmNovelChapter> = emptyList(),
    val content: JmNovelChapterContent? = null,
    val lang: String = "tw",
    val fontSizeSp: Float = 18f,
    val isLoading: Boolean = true,
    val error: UiErrorInfo? = null,
) {
    val currentIndex: Int get() = chapters.indexOfFirst { it.ncid == currentNcid }
    val prevChapter: JmNovelChapter? get() = currentIndex.takeIf { it > 0 }?.let { chapters[it - 1] }
    val nextChapter: JmNovelChapter?
        get() = currentIndex.takeIf { it >= 0 && it + 1 < chapters.size }?.let { chapters[it + 1] }
}

class NovelReaderViewModel(
    initialNcid: String,
    private val novelId: String,
    novelTitle: String,
    chapterTitle: String,
    private val clientManager: JmClientManager,
) : ViewModel() {

    private val _state = MutableStateFlow(
        NovelReaderUiState(
            novelId = novelId,
            novelTitle = novelTitle,
            currentNcid = initialNcid,
            chapterTitle = chapterTitle,
            isLoading = true,
        )
    )
    val state: StateFlow<NovelReaderUiState> = _state.asStateFlow()

    init {
        loadChaptersMetadata()
        loadChapter(initialNcid)
    }

    private fun loadChaptersMetadata() {
        viewModelScope.launch {
            runCatching { clientManager.currentClient().getNovelDetail(novelId) }
                .onSuccess { detail ->
                    _state.value = _state.value.copy(
                        novelTitle = detail.title.ifBlank { _state.value.novelTitle },
                        chapters = detail.chapters,
                    )
                }
        }
    }

    fun loadChapter(ncid: String = _state.value.currentNcid, lang: String = _state.value.lang) {
        val matchedTitle = _state.value.chapters.firstOrNull { it.ncid == ncid }?.title
            ?: _state.value.chapterTitle
        _state.value = _state.value.copy(
            currentNcid = ncid,
            lang = lang,
            chapterTitle = matchedTitle,
            isLoading = true,
            error = null,
        )
        viewModelScope.launch {
            try {
                val chapter = clientManager.currentClient().getNovelChapter(ncid, lang = lang)
                _state.value = _state.value.copy(
                    content = chapter,
                    chapterTitle = chapter.title.ifBlank { matchedTitle },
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

    fun toggleLang() {
        val nextLang = if (_state.value.lang.equals("tw", ignoreCase = true)) "cn" else "tw"
        loadChapter(_state.value.currentNcid, nextLang)
    }

    fun adjustFontSize(delta: Float) {
        val next = (_state.value.fontSizeSp + delta).coerceIn(14f, 28f)
        _state.value = _state.value.copy(fontSizeSp = next)
    }
}
