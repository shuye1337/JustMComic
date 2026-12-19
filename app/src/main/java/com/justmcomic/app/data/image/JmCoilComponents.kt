package com.justmcomic.app.data.image

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.memory.MemoryCache
import coil.request.Options
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.network.ReaderPriorityGate
import com.justmcomic.jm.JmConstants
import com.justmcomic.jm.JmImageDecoder
import com.justmcomic.jm.JmImageDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.nio.ByteBuffer

data class JmCoverRequest(
    val albumId: String,
    val size: String = "_3x4",
    val localCoverPath: String? = null,
    val directImagePath: String? = null,
)

data class JmPageRequest(
    val imageDetail: JmImageDetail,
    val localPath: String? = null,
    val isMemoryPreload: Boolean = false,
)

data class JmImagePipeline(
    val imageLoader: ImageLoader,
    val diskStore: JmImageDiskStore,
)

class JmCoverKeyer : Keyer<JmCoverRequest> {
    override fun key(data: JmCoverRequest, options: Options): String =
        "jm_cover:${data.albumId}:${data.size}:${data.localCoverPath.orEmpty()}:${data.directImagePath.orEmpty()}"
}

class JmPageKeyer : Keyer<JmPageRequest> {
    override fun key(data: JmPageRequest, options: Options): String =
        "jm_page:${data.imageDetail.photoId}:${data.imageDetail.index}:${data.localPath ?: data.imageDetail.filename}"
}

class JmCoverFetcher(
    private val data: JmCoverRequest,
    private val options: Options,
    private val clientManager: JmClientManager,
    private val diskStore: JmImageDiskStore,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val localFile = data.localCoverPath?.let(::File)?.takeIf { it.exists() }
        if (localFile != null) {
            return SourceResult(
                source = ImageSource(file = localFile.toOkioPath(), fileSystem = FileSystem.SYSTEM),
                mimeType = "image/jpeg",
                dataSource = DataSource.DISK,
            )
        }
        val diskKey = JmImageDiskStore.coverKey(
            albumId = data.albumId,
            size = data.size,
            directImagePath = data.directImagePath,
        )
        val (bytes, fromDisk) = diskStore.getOrFetchRawBytes(diskKey) {
            val client = clientManager.currentClient()
            val directPath = data.directImagePath?.trim().orEmpty()
            if (directPath.isNotEmpty()) {
                val url = if (directPath.startsWith("http://") || directPath.startsWith("https://")) {
                    directPath
                } else {
                    val imgDomain = client.getImageDomainList().firstOrNull()
                        ?: JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.first()
                    "${JmConstants.PROTOCOL_HTTPS}$imgDomain/${directPath.trimStart('/')}"
                }
                client.fetchImageBytes(url)
            } else {
                client.fetchAlbumCoverBytes(data.albumId, data.size)
            }
        }
        val buffer = Buffer().write(bytes)
        return SourceResult(
            source = ImageSource(buffer, options.context),
            mimeType = "image/jpeg",
            dataSource = if (fromDisk) DataSource.DISK else DataSource.NETWORK,
        )
    }

    class Factory(
        private val clientManager: JmClientManager,
        private val diskStore: JmImageDiskStore,
    ) : Fetcher.Factory<JmCoverRequest> {
        override fun create(data: JmCoverRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            JmCoverFetcher(data, options, clientManager, diskStore)
    }
}

class JmPageFetcher(
    private val data: JmPageRequest,
    private val options: Options,
    private val clientManager: JmClientManager,
    private val diskStore: JmImageDiskStore,
    private val priorityGate: ReaderPriorityGate,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val localFile = data.localPath?.let(::File)?.takeIf { it.exists() }
        if (localFile != null) {
            val isGif = localFile.extension.equals("gif", ignoreCase = true)
            val drawable = decodeLocalDrawable(localFile, isGif)
            return DrawableResult(
                drawable = drawable,
                isSampled = false,
                dataSource = DataSource.DISK,
            )
        }

        val diskKey = JmImageDiskStore.pageKey(data.imageDetail.photoId, data.imageDetail.filename)
        val fetchAndDecode: suspend () -> FetchResult = {
            val (rawBytes, fromDisk) = diskStore.getOrFetchRawBytes(diskKey) {
                clientManager.currentClient().fetchImageBytes(data.imageDetail.downloadUrl)
            }
            try {
                decodeToResult(rawBytes, fromDisk)
            } catch (decodeError: Throwable) {
                if (!fromDisk) throw decodeError
                // Corrupt cached entry: evict and re-fetch once from network.
                withContext(Dispatchers.IO) { diskStore.remove(diskKey) }
                val (freshBytes, _) = diskStore.getOrFetchRawBytes(diskKey) {
                    clientManager.currentClient().fetchImageBytes(data.imageDetail.downloadUrl)
                }
                decodeToResult(freshBytes, fromDisk = false)
            }
        }

        return if (data.isMemoryPreload) {
            priorityGate.withPreloadSlot { fetchAndDecode() }
        } else {
            priorityGate.withForeground { fetchAndDecode() }
        }
    }

    private suspend fun decodeToResult(bytes: ByteArray, fromDisk: Boolean): DrawableResult {
        if (data.imageDetail.isGif) {
            val drawable = withContext(Dispatchers.Default) {
                decodeGifBytesDrawable(bytes)
            }
            return DrawableResult(
                drawable = drawable,
                isSampled = false,
                dataSource = if (fromDisk) DataSource.DISK else DataSource.NETWORK,
            )
        }
        val scrambleId = data.imageDetail.scrambleId.toIntOrNull()
        val splitCount = JmImageDecoder.calculateSplitCountByUrl(scrambleId, data.imageDetail.downloadUrl)
        val bitmap = withContext(Dispatchers.Default) {
            JmImageDecoder.decodeBytesToBitmap(bytes, splitCount)
        }
        return DrawableResult(
            drawable = BitmapDrawable(options.context.resources, bitmap),
            isSampled = false,
            dataSource = if (fromDisk) DataSource.DISK else DataSource.NETWORK,
        )
    }

    private fun decodeLocalDrawable(file: File, isGif: Boolean): Drawable {
        if (isGif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(file)
            return ImageDecoder.decodeDrawable(source)
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("无法读取离线图片: ${file.absolutePath}")
        return BitmapDrawable(options.context.resources, bitmap)
    }

    private fun decodeGifBytesDrawable(bytes: ByteArray): Drawable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            return ImageDecoder.decodeDrawable(source)
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("无法解码 GIF 图片 (size=${bytes.size})")
        return BitmapDrawable(options.context.resources, bitmap)
    }

    class Factory(
        private val clientManager: JmClientManager,
        private val diskStore: JmImageDiskStore,
        private val priorityGate: ReaderPriorityGate,
    ) : Fetcher.Factory<JmPageRequest> {
        override fun create(data: JmPageRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            JmPageFetcher(data, options, clientManager, diskStore, priorityGate)
    }
}

fun buildJmImagePipeline(
    context: Context,
    clientManager: JmClientManager,
    priorityGate: ReaderPriorityGate = ReaderPriorityGate(),
): JmImagePipeline {
    val cacheDir = File(context.cacheDir, "coil_image_cache")
    val diskCache = DiskCache.Builder()
        .directory(cacheDir)
        .maxSizeBytes(256L * 1024L * 1024L)
        .build()
    val diskStore = JmImageDiskStore(CoilRawByteDiskCache(diskCache))
    val imageLoader = ImageLoader.Builder(context)
        .components {
            add(JmCoverKeyer())
            add(JmPageKeyer())
            add(JmCoverFetcher.Factory(clientManager, diskStore))
            add(JmPageFetcher.Factory(clientManager, diskStore, priorityGate))
        }
        .memoryCache {
            MemoryCache.Builder(context)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache(diskCache)
        .crossfade(true)
        .build()
    return JmImagePipeline(imageLoader = imageLoader, diskStore = diskStore)
}

fun buildJmImageLoader(
    context: Context,
    clientManager: JmClientManager,
): ImageLoader = buildJmImagePipeline(context, clientManager).imageLoader
