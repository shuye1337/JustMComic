package com.justmcomic.app.ui.screens.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.request.ImageRequest
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.image.JmPageRequest
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmEpisode
import com.justmcomic.jm.JmImageDetail
import com.justmcomic.jm.JmMissingContentException
import com.justmcomic.jm.JmPhotoDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ReaderPageItem(
    val index: Int,
    val imageDetail: JmImageDetail,
    val localPath: String? = null,
)

data class ReaderUiState(
    val photoId: String = "",
    val albumId: String = "",
    val albumTitle: String = "",
    val author: String = "",
    val chapterTitle: String = "",
    val chapterIndex: Int = 1,
    val episodes: List<JmEpisode> = emptyList(),
    val pages: List<ReaderPageItem> = emptyList(),
    val currentPage: Int = 0,
    val isLoading: Boolean = true,
    val error: UiErrorInfo? = null,
    val isOfflineSource: Boolean = false,
) {
    val totalPages: Int get() = pages.size
    val currentEpisodePos: Int get() = episodes.indexOfFirst { it.photoId == photoId }
    val hasPrevChapter: Boolean get() = currentEpisodePos > 0
    val hasNextChapter: Boolean get() = currentEpisodePos in 0 until episodes.lastIndex
}

class ReaderViewModel(
    initialPhotoId: String,
    private val initialAlbumId: String,
    initialStartPage: Int,
    private val offlineOnly: Boolean,
    private val context: android.content.Context,
    private val clientManager: JmClientManager,
    private val settingsRepository: SettingsRepository,
    private val readingHistoryRepository: ReadingHistoryRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val imageLoader: ImageLoader,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ReaderUiState(photoId = initialPhotoId, albumId = initialAlbumId, currentPage = initialStartPage)
    )
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private var preloadedPhotoId: String? = null
    private val preloadedIndices = HashSet<Int>()

    init {
        loadChapter(initialPhotoId, initialStartPage.coerceAtLeast(0))
    }

    fun loadChapter(photoId: String, startPage: Int = 0) {
        if (preloadedPhotoId != photoId) {
            preloadedPhotoId = photoId
            preloadedIndices.clear()
        }
        _state.value = _state.value.copy(
            photoId = photoId,
            isLoading = true,
            error = null,
        )
        viewModelScope.launch {
            try {
                val offlinePages = offlineDownloadManager.getOfflinePages(photoId)
                val offlineAlbum = offlineDownloadManager.offlineAlbums.value.firstOrNull {
                    it.album.albumId == initialAlbumId || it.chapters.any { ch -> ch.photoId == photoId }
                }
                val offlineChapter = offlineAlbum?.chapters?.firstOrNull { it.photoId == photoId }

                if (offlinePages.isNotEmpty() && (offlineOnly || offlineChapter?.status == com.justmcomic.app.data.model.DownloadStatus.COMPLETED)) {
                    val items = offlinePages.mapIndexed { idx, rec ->
                        val syntheticDetail = JmImageDetail(
                            photoId = photoId,
                            scrambleId = offlineChapter?.scrambleId.orEmpty().ifEmpty { "220980" },
                            imageUrl = "file://${rec.localPath}",
                            fileName = rec.fileName.substringBeforeLast('.'),
                            fileSuffix = ".${rec.fileName.substringAfterLast('.', "webp")}",
                            index = idx + 1,
                        )
                        ReaderPageItem(index = idx, imageDetail = syntheticDetail, localPath = rec.localPath)
                    }
                    val episodes = offlineAlbum?.chapters?.map {
                        JmEpisode(photoId = it.photoId, sort = it.sortOrder, title = it.title)
                    }.orEmpty()
                    val clampedStart = startPage.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                    val chIndex = (episodes.indexOfFirst { it.photoId == photoId }.takeIf { it >= 0 } ?: 0) + 1
                    _state.value = ReaderUiState(
                        photoId = photoId,
                        albumId = offlineAlbum?.album?.albumId ?: initialAlbumId,
                        albumTitle = offlineAlbum?.album?.title.orEmpty(),
                        author = offlineAlbum?.album?.author.orEmpty(),
                        chapterTitle = offlineChapter?.title.orEmpty(),
                        chapterIndex = chIndex,
                        episodes = episodes,
                        pages = items,
                        currentPage = clampedStart,
                        isLoading = false,
                        isOfflineSource = true,
                    )
                    preloadNearbyPages(clampedStart, items)
                    persistHistory()
                    return@launch
                }

                val client = clientManager.currentClient()
                val photo: JmPhotoDetail = try {
                    client.getPhotoDetail(
                        photoId = photoId,
                        fetchAlbum = true,
                        fetchScrambleId = true,
                    )
                } catch (missing: JmMissingContentException) {
                    if (photoId == initialAlbumId) {
                        val album = client.getAlbumDetail(initialAlbumId)
                        val firstEpId = album.episodeList.firstOrNull()?.photoId ?: throw missing
                        if (firstEpId == photoId) throw missing
                        preloadedPhotoId = firstEpId
                        preloadedIndices.clear()
                        client.getPhotoDetail(
                            photoId = firstEpId,
                            fetchAlbum = true,
                            fetchScrambleId = true,
                        )
                    } else {
                        throw missing
                    }
                }
                val resolvedOfflinePages = if (photo.photoId == photoId) {
                    offlinePages
                } else {
                    offlineDownloadManager.getOfflinePages(photo.photoId)
                }
                val localByIdx = resolvedOfflinePages.associateBy { it.pageIndex }
                val items = photo.createImageDetails().mapIndexed { idx, detail ->
                    ReaderPageItem(
                        index = idx,
                        imageDetail = detail,
                        localPath = localByIdx[idx]?.localPath,
                    )
                }
                val album = photo.fromAlbum
                val episodes = album?.episodeList?.takeIf { it.isNotEmpty() }
                    ?: listOf(JmEpisode(photoId = photo.photoId, sort = photo.sort, title = photo.name))
                val clampedStart = startPage.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                val epPos = episodes.indexOfFirst { it.photoId == photoId }
                val chIndex = if (epPos >= 0) epPos + 1 else photo.albumIndex

                _state.value = ReaderUiState(
                    photoId = photo.photoId,
                    albumId = album?.albumId ?: photo.albumId,
                    albumTitle = album?.name ?: photo.name,
                    author = album?.author ?: photo.author,
                    chapterTitle = photo.name.ifBlank { "第${chIndex}話" },
                    chapterIndex = chIndex,
                    episodes = episodes,
                    pages = items,
                    currentPage = clampedStart,
                    isLoading = false,
                    isOfflineSource = false,
                )
                preloadNearbyPages(clampedStart, items)
                persistHistory()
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

    fun onPageChanged(pageIndex: Int) {
        val cur = _state.value
        if (cur.pages.isEmpty()) return
        val clamped = pageIndex.coerceIn(0, cur.pages.lastIndex)
        if (clamped == cur.currentPage) return
        _state.value = cur.copy(currentPage = clamped)
        preloadNearbyPages(clamped, cur.pages)
        persistHistory()
    }

    fun openPrevChapter() {
        val cur = _state.value
        val pos = cur.currentEpisodePos
        if (pos > 0) {
            loadChapter(cur.episodes[pos - 1].photoId, startPage = 0)
        }
    }

    fun openNextChapter() {
        val cur = _state.value
        val pos = cur.currentEpisodePos
        if (pos in 0 until cur.episodes.lastIndex) {
            loadChapter(cur.episodes[pos + 1].photoId, startPage = 0)
        }
    }

    fun updateReaderMode(mode: ReaderMode) {
        settingsRepository.update { it.copy(defaultReaderMode = mode) }
    }

    fun updateVolumeKeyTurnPage(enabled: Boolean) {
        settingsRepository.update { it.copy(volumeKeyTurnPage = enabled) }
    }

    fun updateKeepScreenOn(enabled: Boolean) {
        settingsRepository.update { it.copy(keepScreenOn = enabled) }
    }

    fun updateWebtoonSpacing(dp: Int) {
        settingsRepository.update { it.copy(webtoonPageSpacingDp = dp) }
    }

    fun updateShowStatusHud(show: Boolean) {
        settingsRepository.update { it.copy(showReaderStatusHud = show) }
    }

    fun updateBrightness(value: Float) {
        settingsRepository.update { it.copy(readerBrightness = value) }
    }

    private fun preloadNearbyPages(center: Int, pages: List<ReaderPageItem>) {
        if (pages.isEmpty()) return
        val start = (center + 1).coerceAtMost(pages.size)
        val end = (center + 5).coerceAtMost(pages.lastIndex)
        for (i in start..end) {
            if (!preloadedIndices.add(i)) continue
            val item = pages[i]
            val request = ImageRequest.Builder(context)
                .data(JmPageRequest(item.imageDetail, item.localPath))
                .build()
            imageLoader.enqueue(request)
        }
    }

    private fun persistHistory() {
        val cur = _state.value
        if (cur.albumId.isBlank() || cur.photoId.isBlank() || cur.totalPages <= 0) return
        viewModelScope.launch {
            readingHistoryRepository.recordProgress(
                ReadingHistoryRecord(
                    albumId = cur.albumId,
                    albumTitle = cur.albumTitle.ifBlank { "JM${cur.albumId}" },
                    author = cur.author,
                    photoId = cur.photoId,
                    chapterTitle = cur.chapterTitle,
                    chapterIndex = cur.chapterIndex,
                    pageIndex = cur.currentPage,
                    totalPages = cur.totalPages,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
        }
    }
}
