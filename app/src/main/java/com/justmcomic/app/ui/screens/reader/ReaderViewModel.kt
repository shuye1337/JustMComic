package com.justmcomic.app.ui.screens.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.request.Disposable
import coil.request.ImageRequest
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.image.JmImageDiskStore
import com.justmcomic.app.data.image.JmPageRequest
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.network.NetworkKind
import com.justmcomic.app.data.network.NetworkMonitor
import com.justmcomic.app.data.network.ReaderPriorityGate
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.app.ui.components.UiErrorInfo
import com.justmcomic.jm.JmEpisode
import com.justmcomic.jm.JmImageDetail
import com.justmcomic.jm.JmMissingContentException
import com.justmcomic.jm.JmPhotoDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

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
    private val imageDiskStore: JmImageDiskStore? = null,
    private val networkMonitor: NetworkMonitor? = null,
    private val priorityGate: ReaderPriorityGate? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ReaderUiState(photoId = initialPhotoId, albumId = initialAlbumId, currentPage = initialStartPage)
    )
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private var chapterLoadJob: Job? = null
    private var albumMetadataJob: Job? = null
    private var nextChapterPrefetchJob: Job? = null
    private var prefetchedNextPhotoId: String? = null
    private var activePhotoIdForPreload: String? = null
    private val diskPreloadJobs = ConcurrentHashMap<String, Job>()
    private val memoryPreloadDisposables = HashMap<String, Disposable>()
    private val completedDiskPreloads: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        loadChapter(initialPhotoId, initialStartPage.coerceAtLeast(0))
    }

    fun loadChapter(photoId: String, startPage: Int = 0, forceRefresh: Boolean = false) {
        chapterLoadJob?.cancel()
        albumMetadataJob?.cancel()
        cancelAllPreloads()
        activePhotoIdForPreload = photoId
        prefetchedNextPhotoId = null

        _state.value = _state.value.copy(
            photoId = photoId,
            isLoading = true,
            error = null,
        )
        chapterLoadJob = viewModelScope.launch {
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
                // Decouple album metadata from chapter page rendering so page 1 starts downloading ASAP.
                val photo: JmPhotoDetail = try {
                    client.getPhotoDetail(
                        photoId = photoId,
                        fetchAlbum = false,
                        fetchScrambleId = true,
                        forceRefresh = forceRefresh,
                    )
                } catch (missing: JmMissingContentException) {
                    if (photoId == initialAlbumId) {
                        val album = client.getAlbumDetail(initialAlbumId, forceRefresh = forceRefresh)
                        val firstEpId = album.episodeList.firstOrNull()?.photoId ?: throw missing
                        if (firstEpId == photoId) throw missing
                        activePhotoIdForPreload = firstEpId
                        client.getPhotoDetail(
                            photoId = firstEpId,
                            fetchAlbum = false,
                            fetchScrambleId = true,
                            forceRefresh = forceRefresh,
                        ).copy(fromAlbum = album)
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
                val initialAlbum = photo.fromAlbum
                val existingEpisodes = _state.value.episodes.takeIf {
                    it.any { ep -> ep.photoId == photo.photoId }
                }
                val episodes = initialAlbum?.episodeList?.takeIf { it.isNotEmpty() }
                    ?: existingEpisodes
                    ?: listOf(JmEpisode(photoId = photo.photoId, sort = photo.sort, title = photo.name))
                val clampedStart = startPage.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                val epPos = episodes.indexOfFirst { it.photoId == photo.photoId }
                val chIndex = if (epPos >= 0) epPos + 1 else photo.albumIndex
                val resolvedAlbumId = initialAlbum?.albumId ?: photo.albumId

                _state.value = ReaderUiState(
                    photoId = photo.photoId,
                    albumId = resolvedAlbumId,
                    albumTitle = initialAlbum?.name ?: _state.value.albumTitle.ifBlank { photo.name },
                    author = initialAlbum?.author ?: _state.value.author.ifBlank { photo.author },
                    chapterTitle = photo.name.ifBlank { "第${chIndex}話" },
                    chapterIndex = chIndex,
                    episodes = episodes,
                    pages = items,
                    currentPage = clampedStart,
                    isLoading = false,
                    isOfflineSource = false,
                )
                activePhotoIdForPreload = photo.photoId
                preloadNearbyPages(clampedStart, items)
                persistHistory()

                if (initialAlbum == null && resolvedAlbumId.isNotBlank()) {
                    hydrateAlbumMetadataAsync(
                        targetPhotoId = photo.photoId,
                        albumId = resolvedAlbumId,
                        fallbackSort = photo.albumIndex,
                        forceRefresh = forceRefresh,
                    )
                }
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

    private fun hydrateAlbumMetadataAsync(
        targetPhotoId: String,
        albumId: String,
        fallbackSort: Int,
        forceRefresh: Boolean,
    ) {
        albumMetadataJob?.cancel()
        albumMetadataJob = viewModelScope.launch {
            runCatching {
                clientManager.currentClient().getAlbumDetail(albumId, forceRefresh = forceRefresh)
            }.onSuccess { album ->
                val cur = _state.value
                if (cur.photoId != targetPhotoId) return@onSuccess
                val episodes = album.episodeList.takeIf { it.isNotEmpty() } ?: cur.episodes
                val epPos = episodes.indexOfFirst { it.photoId == targetPhotoId }
                val chIndex = if (epPos >= 0) epPos + 1 else fallbackSort
                _state.value = cur.copy(
                    albumId = album.albumId,
                    albumTitle = album.name.ifBlank { cur.albumTitle },
                    author = album.author.ifBlank { cur.author },
                    episodes = episodes,
                    chapterIndex = chIndex,
                )
                persistHistory()
                maybePrefetchNextChapter(cur.currentPage, cur.pages)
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
        val photoId = activePhotoIdForPreload ?: _state.value.photoId
        val netKind = networkMonitor?.state?.value?.kind ?: NetworkKind.WIFI_UNMETERED
        if (netKind == NetworkKind.OFFLINE) {
            cancelAllPreloads()
            return
        }

        val last = pages.lastIndex
        val diskRange = when (netKind) {
            NetworkKind.WIFI_UNMETERED -> (center - 1).coerceAtLeast(0)..(center + WIFI_PRELOAD_AHEAD).coerceAtMost(last)
            NetworkKind.CELLULAR_METERED -> (center + 1).coerceAtMost(pages.size)..(center + CELLULAR_PRELOAD_AHEAD).coerceAtMost(last)
            NetworkKind.OFFLINE -> IntRange.EMPTY
        }
        val memoryRange = (center + 1).coerceAtMost(pages.size)..(center + MEMORY_DECODE_AHEAD).coerceAtMost(last)

        val desiredDiskKeys = HashSet<String>()
        for (i in diskRange) {
            if (i != center) desiredDiskKeys.add("$photoId:$i")
        }
        val desiredMemoryKeys = HashSet<String>()
        for (i in memoryRange) {
            desiredMemoryKeys.add("$photoId:$i")
        }

        // Cancel stale preloads outside the current reading window so jumps never queue behind old pages.
        val diskIter = diskPreloadJobs.entries.iterator()
        while (diskIter.hasNext()) {
            val (key, job) = diskIter.next()
            if (key !in desiredDiskKeys) {
                job.cancel()
                diskIter.remove()
            }
        }
        val memIter = memoryPreloadDisposables.entries.iterator()
        while (memIter.hasNext()) {
            val (key, disposable) = memIter.next()
            if (key !in desiredMemoryKeys) {
                disposable.dispose()
                memIter.remove()
            }
        }

        // Ordered nearest-first so imminent pages warm up before farther ones.
        val orderedDiskIndices = buildList {
            for (i in (center + 1)..diskRange.last) {
                if (i in pages.indices) add(i)
            }
            if (diskRange.first < center && diskRange.first in pages.indices) {
                add(diskRange.first)
            }
        }

        val store = imageDiskStore
        if (store != null) {
            for (idx in orderedDiskIndices) {
                val item = pages[idx]
                if (item.localPath != null) continue
                val key = "$photoId:$idx"
                if (key in completedDiskPreloads || diskPreloadJobs[key]?.isActive == true) continue
                val diskKey = JmImageDiskStore.pageKey(item.imageDetail.photoId, item.imageDetail.filename)
                val job = viewModelScope.launch(Dispatchers.IO) {
                    val runFetch: suspend () -> Unit = {
                        runCatching {
                            store.prefetchRawToDisk(diskKey) {
                                clientManager.currentClient().fetchImageBytes(item.imageDetail.downloadUrl)
                            }
                        }.onSuccess {
                            completedDiskPreloads.add(key)
                        }
                    }
                    if (priorityGate != null) {
                        priorityGate.withPreloadSlot { runFetch() }
                    } else {
                        runFetch()
                    }
                    diskPreloadJobs.remove(key)
                }
                diskPreloadJobs[key] = job
            }
        }

        for (idx in memoryRange) {
            val item = pages[idx]
            val key = "$photoId:$idx"
            if (memoryPreloadDisposables[key]?.isDisposed == false) continue
            val request = ImageRequest.Builder(context)
                .data(JmPageRequest(item.imageDetail, item.localPath, isMemoryPreload = true))
                .build()
            memoryPreloadDisposables[key] = imageLoader.enqueue(request)
        }

        maybePrefetchNextChapter(center, pages)
    }

    private fun maybePrefetchNextChapter(center: Int, pages: List<ReaderPageItem>) {
        val netKind = networkMonitor?.state?.value?.kind ?: NetworkKind.WIFI_UNMETERED
        if (netKind != NetworkKind.WIFI_UNMETERED) return
        val store = imageDiskStore ?: return
        val cur = _state.value
        if (cur.isOfflineSource || !cur.hasNextChapter || pages.isEmpty()) return
        if (center < pages.lastIndex - NEXT_CHAPTER_PREFETCH_TRIGGER_FROM_END) return
        val nextEp = cur.episodes.getOrNull(cur.currentEpisodePos + 1) ?: return
        if (prefetchedNextPhotoId == nextEp.photoId || nextChapterPrefetchJob?.isActive == true) return
        if (offlineDownloadManager.getOfflinePages(nextEp.photoId).isNotEmpty()) return

        prefetchedNextPhotoId = nextEp.photoId
        nextChapterPrefetchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val client = clientManager.currentClient()
                val nextPhoto = client.getPhotoDetail(
                    photoId = nextEp.photoId,
                    fetchAlbum = false,
                    fetchScrambleId = true,
                )
                val firstPages = nextPhoto.createImageDetails().take(NEXT_CHAPTER_PREFETCH_PAGES)
                for (detail in firstPages) {
                    val diskKey = JmImageDiskStore.pageKey(detail.photoId, detail.filename)
                    val fetch: suspend () -> Unit = {
                        runCatching {
                            store.prefetchRawToDisk(diskKey) {
                                client.fetchImageBytes(detail.downloadUrl)
                            }
                        }
                    }
                    if (priorityGate != null) {
                        priorityGate.withPreloadSlot { fetch() }
                    } else {
                        fetch()
                    }
                }
            }
        }
    }

    private fun cancelAllPreloads() {
        for (job in diskPreloadJobs.values) {
            job.cancel()
        }
        diskPreloadJobs.clear()
        for (disposable in memoryPreloadDisposables.values) {
            disposable.dispose()
        }
        memoryPreloadDisposables.clear()
        completedDiskPreloads.clear()
        nextChapterPrefetchJob?.cancel()
        nextChapterPrefetchJob = null
    }

    override fun onCleared() {
        super.onCleared()
        chapterLoadJob?.cancel()
        albumMetadataJob?.cancel()
        cancelAllPreloads()
    }

    companion object {
        private const val WIFI_PRELOAD_AHEAD = 10
        private const val CELLULAR_PRELOAD_AHEAD = 3
        private const val MEMORY_DECODE_AHEAD = 2
        private const val NEXT_CHAPTER_PREFETCH_TRIGGER_FROM_END = 3
        private const val NEXT_CHAPTER_PREFETCH_PAGES = 3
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
