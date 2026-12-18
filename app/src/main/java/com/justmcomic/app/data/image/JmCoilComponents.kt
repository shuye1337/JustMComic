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
import com.justmcomic.jm.JmConstants
import com.justmcomic.jm.JmImageDetail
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
        val client = clientManager.currentClient()
        val directPath = data.directImagePath?.trim().orEmpty()
        val bytes = if (directPath.isNotEmpty()) {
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
        val buffer = Buffer().write(bytes)
        return SourceResult(
            source = ImageSource(buffer, options.context),
            mimeType = "image/jpeg",
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(private val clientManager: JmClientManager) : Fetcher.Factory<JmCoverRequest> {
        override fun create(data: JmCoverRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            JmCoverFetcher(data, options, clientManager)
    }
}

class JmPageFetcher(
    private val data: JmPageRequest,
    private val options: Options,
    private val clientManager: JmClientManager,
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

        val client = clientManager.currentClient()
        if (data.imageDetail.isGif) {
            val bytes = client.fetchImageBytes(data.imageDetail.downloadUrl)
            val drawable = decodeGifBytesDrawable(bytes)
            return DrawableResult(
                drawable = drawable,
                isSampled = false,
                dataSource = DataSource.NETWORK,
            )
        }

        val bitmap = client.fetchDecodedImage(data.imageDetail, decode = true)
        return DrawableResult(
            drawable = BitmapDrawable(options.context.resources, bitmap),
            isSampled = false,
            dataSource = DataSource.NETWORK,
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

    class Factory(private val clientManager: JmClientManager) : Fetcher.Factory<JmPageRequest> {
        override fun create(data: JmPageRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            JmPageFetcher(data, options, clientManager)
    }
}

fun buildJmImageLoader(
    context: Context,
    clientManager: JmClientManager,
): ImageLoader {
    val cacheDir = File(context.cacheDir, "coil_image_cache")
    return ImageLoader.Builder(context)
        .components {
            add(JmCoverKeyer())
            add(JmPageKeyer())
            add(JmCoverFetcher.Factory(clientManager))
            add(JmPageFetcher.Factory(clientManager))
        }
        .memoryCache {
            MemoryCache.Builder(context)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir)
                .maxSizeBytes(256L * 1024L * 1024L)
                .build()
        }
        .crossfade(true)
        .build()
}
