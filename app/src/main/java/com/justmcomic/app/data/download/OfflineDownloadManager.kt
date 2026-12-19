package com.justmcomic.app.data.download

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.justmcomic.app.data.image.JmImageDiskStore
import com.justmcomic.app.data.local.AppDatabase
import com.justmcomic.app.data.model.DownloadStatus
import com.justmcomic.app.data.model.DownloadTaskState
import com.justmcomic.app.data.model.OfflineAlbumRecord
import com.justmcomic.app.data.model.OfflineAlbumWithChapters
import com.justmcomic.app.data.model.OfflineChapterRecord
import com.justmcomic.app.data.model.OfflinePageRecord
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.network.ReaderPriorityGate
import com.justmcomic.jm.JmAlbumDetail
import com.justmcomic.jm.JmEpisode
import com.justmcomic.jm.JmImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class OfflineDownloadManager(
    private val context: Context,
    private val database: AppDatabase,
    private val clientManager: JmClientManager,
    private val imageDiskStore: JmImageDiskStore? = null,
    private val priorityGate: ReaderPriorityGate? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val chapterSemaphore = Semaphore(2)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val rootDir: File by lazy {
        File(context.filesDir, "downloads").apply { mkdirs() }
    }

    private val _offlineAlbums = MutableStateFlow(database.getOfflineAlbumsWithChapters())
    val offlineAlbums: StateFlow<List<OfflineAlbumWithChapters>> = _offlineAlbums.asStateFlow()

    private val _tasks = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val tasks: StateFlow<Map<String, DownloadTaskState>> = _tasks.asStateFlow()

    init {
        recoverInterruptedDownloads()
    }

    private fun recoverInterruptedDownloads() {
        val allChapters = database.getAllOfflineChapters()
        var changed = false
        for (ch in allChapters) {
            if (ch.status == DownloadStatus.DOWNLOADING || ch.status == DownloadStatus.QUEUED) {
                database.upsertOfflineChapter(ch.copy(status = DownloadStatus.PAUSED))
                changed = true
            }
        }
        if (changed) {
            _offlineAlbums.value = database.getOfflineAlbumsWithChapters()
        }
    }

    fun getOfflinePages(photoId: String): List<OfflinePageRecord> =
        database.getOfflinePages(photoId)

    fun isChapterDownloaded(photoId: String): Boolean =
        database.getAllOfflineChapters().any {
            it.photoId == photoId && it.status == DownloadStatus.COMPLETED
        }

    fun getDownloadedPhotoIds(): Set<String> =
        database.getAllOfflineChapters()
            .filter { it.status == DownloadStatus.COMPLETED }
            .mapTo(HashSet()) { it.photoId }

    fun enqueueChapters(album: JmAlbumDetail, episodes: List<JmEpisode>) {
        if (episodes.isEmpty()) return
        scope.launch {
            val albumDir = File(rootDir, album.albumId).apply { mkdirs() }
            val coverFile = File(albumDir, "cover.jpg")
            if (!coverFile.exists()) {
                runCatching {
                    val coverBytes = clientManager.currentClient().fetchAlbumCoverBytes(album.albumId, "_3x4")
                    coverFile.writeBytes(coverBytes)
                }
            }
            database.upsertOfflineAlbum(
                OfflineAlbumRecord(
                    albumId = album.albumId,
                    title = album.name,
                    author = album.author,
                    tags = album.tags,
                    description = album.description,
                    coverLocalPath = coverFile.takeIf { it.exists() }?.absolutePath,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
            for (ep in episodes) {
                enqueueSingleEpisode(album, ep)
            }
            refreshOfflineAlbums()
        }
    }

    private fun enqueueSingleEpisode(album: JmAlbumDetail, ep: JmEpisode) {
        if (activeJobs[ep.photoId]?.isActive == true) return
        val existing = database.getAllOfflineChapters().firstOrNull { it.photoId == ep.photoId }
        if (existing?.status == DownloadStatus.COMPLETED) return

        val chapterDir = File(File(rootDir, album.albumId), ep.photoId).apply { mkdirs() }
        val chapterTitle = ep.title.ifBlank { "第${ep.sort}話" }

        database.upsertOfflineChapter(
            OfflineChapterRecord(
                photoId = ep.photoId,
                albumId = album.albumId,
                sortOrder = ep.sort,
                title = chapterTitle,
                scrambleId = existing?.scrambleId.orEmpty(),
                pageCount = existing?.pageCount ?: 0,
                status = DownloadStatus.QUEUED,
                downloadedPages = existing?.downloadedPages ?: 0,
                localDir = chapterDir.absolutePath,
                updatedAtMillis = System.currentTimeMillis(),
            )
        )
        updateTask(
            DownloadTaskState(
                photoId = ep.photoId,
                albumId = album.albumId,
                albumTitle = album.name,
                chapterTitle = chapterTitle,
                downloadedPages = existing?.downloadedPages ?: 0,
                totalPages = existing?.pageCount ?: 0,
                status = DownloadStatus.QUEUED,
            )
        )

        val job = scope.launch {
            chapterSemaphore.withPermit {
                executeChapterDownload(album.albumId, album.name, ep, chapterTitle, chapterDir)
            }
        }
        activeJobs[ep.photoId] = job
    }

    private suspend fun executeChapterDownload(
        albumId: String,
        albumTitle: String,
        ep: JmEpisode,
        chapterTitle: String,
        chapterDir: File,
    ) {
        try {
            val client = clientManager.currentClient()
            val photo = client.getPhotoDetail(ep.photoId, fetchAlbum = false, fetchScrambleId = true)
            val details = photo.createImageDetails()
            val total = details.size

            val existingPages = database.getOfflinePages(ep.photoId).associateBy { it.pageIndex }
            val completedCount = AtomicInteger(existingPages.count { (_, page) -> File(page.localPath).exists() })
            val progressMutex = Mutex()
            val pageSemaphore = Semaphore(PAGES_PER_CHAPTER_CONCURRENCY)

            database.upsertOfflineChapter(
                OfflineChapterRecord(
                    photoId = ep.photoId,
                    albumId = albumId,
                    sortOrder = ep.sort,
                    title = chapterTitle,
                    scrambleId = photo.scrambleId,
                    pageCount = total,
                    status = DownloadStatus.DOWNLOADING,
                    downloadedPages = completedCount.get(),
                    localDir = chapterDir.absolutePath,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
            updateTask(
                DownloadTaskState(
                    photoId = ep.photoId,
                    albumId = albumId,
                    albumTitle = albumTitle,
                    chapterTitle = chapterTitle,
                    downloadedPages = completedCount.get(),
                    totalPages = total,
                    status = DownloadStatus.DOWNLOADING,
                )
            )
            refreshOfflineAlbums()

            coroutineScope {
                details.withIndex().map { (idx, imageDetail) ->
                    launch {
                        val existing = existingPages[idx]
                        if (existing != null && File(existing.localPath).exists()) {
                            return@launch
                        }
                        pageSemaphore.withPermit {
                            // Yield to active foreground online reading before fetching offline pages.
                            priorityGate?.awaitIdle()
                            val ext = if (imageDetail.isGif) "gif" else "webp"
                            val outFile = File(chapterDir, "${idx.toString().padStart(5, '0')}.$ext")
                            val diskKey = JmImageDiskStore.pageKey(imageDetail.photoId, imageDetail.filename)
                            val cachedRaw = withContext(Dispatchers.IO) {
                                imageDiskStore?.readCachedRawBytes(diskKey)
                            }
                            val rawBytes = cachedRaw ?: client.fetchImageBytes(imageDetail.downloadUrl)
                            val bytes = if (imageDetail.isGif) {
                                rawBytes
                            } else {
                                val scrambleId = imageDetail.scrambleId.toIntOrNull()
                                val splitCount = JmImageDecoder.calculateSplitCountByUrl(scrambleId, imageDetail.downloadUrl)
                                if (splitCount <= 0) {
                                    rawBytes
                                } else {
                                    withContext(Dispatchers.Default) {
                                        JmImageDecoder.decodeImageBytes(
                                            bytes = rawBytes,
                                            num = splitCount,
                                            outputFormat = webpOutputFormat(),
                                            quality = 90,
                                        )
                                    }
                                }
                            }
                            withContext(Dispatchers.IO) {
                                outFile.writeBytes(bytes)
                            }
                            progressMutex.withLock {
                                database.upsertOfflinePage(
                                    OfflinePageRecord(
                                        photoId = ep.photoId,
                                        pageIndex = idx,
                                        fileName = outFile.name,
                                        localPath = outFile.absolutePath,
                                    )
                                )
                                val done = completedCount.incrementAndGet()
                                database.upsertOfflineChapter(
                                    OfflineChapterRecord(
                                        photoId = ep.photoId,
                                        albumId = albumId,
                                        sortOrder = ep.sort,
                                        title = chapterTitle,
                                        scrambleId = photo.scrambleId,
                                        pageCount = total,
                                        status = DownloadStatus.DOWNLOADING,
                                        downloadedPages = done,
                                        localDir = chapterDir.absolutePath,
                                        updatedAtMillis = System.currentTimeMillis(),
                                    )
                                )
                                updateTask(
                                    DownloadTaskState(
                                        photoId = ep.photoId,
                                        albumId = albumId,
                                        albumTitle = albumTitle,
                                        chapterTitle = chapterTitle,
                                        downloadedPages = done,
                                        totalPages = total,
                                        status = DownloadStatus.DOWNLOADING,
                                    )
                                )
                            }
                        }
                    }
                }.joinAll()
            }

            database.upsertOfflineChapter(
                OfflineChapterRecord(
                    photoId = ep.photoId,
                    albumId = albumId,
                    sortOrder = ep.sort,
                    title = chapterTitle,
                    scrambleId = photo.scrambleId,
                    pageCount = total,
                    status = DownloadStatus.COMPLETED,
                    downloadedPages = total,
                    localDir = chapterDir.absolutePath,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
            updateTask(
                DownloadTaskState(
                    photoId = ep.photoId,
                    albumId = albumId,
                    albumTitle = albumTitle,
                    chapterTitle = chapterTitle,
                    downloadedPages = total,
                    totalPages = total,
                    status = DownloadStatus.COMPLETED,
                )
            )
            refreshOfflineAlbums()
        } catch (ce: CancellationException) {
            val current = database.getAllOfflineChapters().firstOrNull { it.photoId == ep.photoId }
            if (current != null && current.status != DownloadStatus.COMPLETED) {
                database.upsertOfflineChapter(current.copy(status = DownloadStatus.PAUSED))
                updateTask(
                    DownloadTaskState(
                        photoId = ep.photoId,
                        albumId = albumId,
                        albumTitle = albumTitle,
                        chapterTitle = chapterTitle,
                        downloadedPages = current.downloadedPages,
                        totalPages = current.pageCount,
                        status = DownloadStatus.PAUSED,
                    )
                )
                refreshOfflineAlbums()
            }
            throw ce
        } catch (t: Throwable) {
            clientManager.handleAuthExceptionIfNeeded(t)
            val current = database.getAllOfflineChapters().firstOrNull { it.photoId == ep.photoId }
            if (current != null) {
                database.upsertOfflineChapter(current.copy(status = DownloadStatus.FAILED))
                updateTask(
                    DownloadTaskState(
                        photoId = ep.photoId,
                        albumId = albumId,
                        albumTitle = albumTitle,
                        chapterTitle = chapterTitle,
                        downloadedPages = current.downloadedPages,
                        totalPages = current.pageCount,
                        status = DownloadStatus.FAILED,
                        errorMessage = t.message ?: "下载失败",
                    )
                )
                refreshOfflineAlbums()
            }
        } finally {
            activeJobs.remove(ep.photoId)
        }
    }

    fun pauseChapter(photoId: String) {
        activeJobs.remove(photoId)?.cancel()
    }

    fun resumeChapter(albumRecord: OfflineAlbumRecord, chapter: OfflineChapterRecord) {
        if (activeJobs[chapter.photoId]?.isActive == true) return
        val fakeAlbum = JmAlbumDetail(
            albumId = albumRecord.albumId,
            scrambleId = chapter.scrambleId,
            name = albumRecord.title,
            episodeList = emptyList(),
            pageCount = chapter.pageCount,
            pubDate = "",
            updateDate = "",
            likes = "0",
            views = "0",
            commentCount = 0,
            works = emptyList(),
            actors = emptyList(),
            authors = listOf(albumRecord.author),
            tags = albumRecord.tags,
            description = albumRecord.description,
        )
        val ep = JmEpisode(
            photoId = chapter.photoId,
            sort = chapter.sortOrder,
            title = chapter.title,
        )
        enqueueSingleEpisode(fakeAlbum, ep)
        refreshOfflineAlbums()
    }

    fun deleteChapter(albumId: String, photoId: String) {
        activeJobs.remove(photoId)?.cancel()
        scope.launch {
            database.deleteOfflineChapter(photoId)
            File(File(rootDir, albumId), photoId).deleteRecursively()
            val remaining = database.getAllOfflineChapters().any { it.albumId == albumId }
            if (!remaining) {
                database.deleteOfflineAlbum(albumId)
                File(rootDir, albumId).deleteRecursively()
            }
            _tasks.value = _tasks.value - photoId
            refreshOfflineAlbums()
        }
    }

    fun deleteAlbum(albumId: String) {
        val chapters = database.getAllOfflineChapters().filter { it.albumId == albumId }
        for (ch in chapters) {
            activeJobs.remove(ch.photoId)?.cancel()
        }
        scope.launch {
            database.deleteOfflineAlbum(albumId)
            File(rootDir, albumId).deleteRecursively()
            val ids = chapters.map { it.photoId }.toSet()
            _tasks.value = _tasks.value - ids
            refreshOfflineAlbums()
        }
    }

    suspend fun clearAllDownloads() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        withContext(Dispatchers.IO) {
            database.clearAllOffline()
            rootDir.deleteRecursively()
            rootDir.mkdirs()
            _tasks.value = emptyMap()
            refreshOfflineAlbums()
        }
    }

    suspend fun calculateTotalStorageBytes(): Long = withContext(Dispatchers.IO) {
        rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun updateTask(task: DownloadTaskState) {
        _tasks.value = _tasks.value + (task.photoId to task)
    }

    private fun refreshOfflineAlbums() {
        _offlineAlbums.value = database.getOfflineAlbumsWithChapters()
    }

    @Suppress("DEPRECATION")
    private fun webpOutputFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    companion object {
        private const val PAGES_PER_CHAPTER_CONCURRENCY = 2
    }
}
