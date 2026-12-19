package com.justmcomic.app.data.image

import coil.annotation.ExperimentalCoilApi
import coil.disk.DiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import java.net.URI
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Minimal byte-oriented disk cache abstraction so [JmImageDiskStore] is testable on the JVM.
 */
interface RawByteDiskCache {
    fun read(key: String): ByteArray?
    fun write(key: String, bytes: ByteArray)
    fun remove(key: String)
}

/**
 * Adapter backed by Coil's 256MB [DiskCache], preserving lossless raw image bytes.
 */
@OptIn(ExperimentalCoilApi::class)
class CoilRawByteDiskCache(
    private val diskCache: DiskCache,
) : RawByteDiskCache {

    override fun read(key: String): ByteArray? {
        val snapshot = diskCache.openSnapshot(key) ?: return null
        return snapshot.use { snap ->
            runCatching {
                FileSystem.SYSTEM.read(snap.data) { readByteArray() }
            }.getOrNull()
        }
    }

    override fun write(key: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val editor = diskCache.openEditor(key) ?: return
        var committed = false
        try {
            FileSystem.SYSTEM.write(editor.data) {
                write(bytes)
            }
            editor.commit()
            committed = true
        } finally {
            if (!committed) {
                runCatching { editor.abort() }
            }
        }
    }

    override fun remove(key: String) {
        runCatching { diskCache.remove(key) }
    }
}

/**
 * Lossless raw-byte image cache with domain-independent keys and per-key Single-Flight deduplication.
 *
 * Raw bytes are cached exactly as returned by the CDN (no downsampling or lossy re-encoding).
 * Static comic pages are descrambled in memory at decode time using `ARGB_8888`.
 */
class JmImageDiskStore(
    private val backend: RawByteDiskCache,
) {
    private class KeyLock(
        val mutex: Mutex = Mutex(),
        var refCount: Int = 0,
    )

    private val lockMapGuard = ReentrantLock()
    private val keyLocks = HashMap<String, KeyLock>()

    fun readCachedRawBytes(key: String): ByteArray? {
        val bytes = backend.read(key) ?: return null
        if (bytes.isEmpty() || looksLikeNonImagePayload(bytes)) {
            backend.remove(key)
            return null
        }
        return bytes
    }

    suspend fun getOrFetchRawBytes(
        key: String,
        fetcher: suspend () -> ByteArray,
    ): Pair<ByteArray, Boolean> {
        withContext(Dispatchers.IO) { readCachedRawBytes(key) }?.let { cached ->
            return cached to true
        }
        val keyLock = acquireKeyLock(key)
        try {
            keyLock.mutex.withLock {
                withContext(Dispatchers.IO) { readCachedRawBytes(key) }?.let { cached ->
                    return cached to true
                }
                val fetched = fetcher()
                require(!looksLikeNonImagePayload(fetched)) {
                    "响应内容不是有效图片数据 (size=${fetched.size})"
                }
                withContext(Dispatchers.IO) {
                    backend.write(key, fetched)
                }
                return fetched to false
            }
        } finally {
            releaseKeyLock(key, keyLock)
        }
    }

    suspend fun prefetchRawToDisk(
        key: String,
        fetcher: suspend () -> ByteArray,
    ): Boolean {
        val (_, fromDisk) = getOrFetchRawBytes(key, fetcher)
        return !fromDisk
    }

    fun remove(key: String) {
        backend.remove(key)
    }

    private fun acquireKeyLock(key: String): KeyLock = lockMapGuard.withLock {
        val entry = keyLocks.getOrPut(key) { KeyLock() }
        entry.refCount++
        entry
    }

    private fun releaseKeyLock(key: String, lock: KeyLock) {
        lockMapGuard.withLock {
            lock.refCount--
            if (lock.refCount <= 0 && keyLocks[key] === lock) {
                keyLocks.remove(key)
            }
        }
    }

    companion object {
        fun coverKey(albumId: String, size: String, directImagePath: String?): String {
            val direct = directImagePath?.trim().orEmpty()
            if (direct.isNotEmpty()) {
                val normalized = normalizeMediaPath(direct)
                return "jm_cover_raw:direct:$normalized"
            }
            return "jm_cover_raw:$albumId:$size"
        }

        fun pageKey(photoId: String, filename: String): String =
            "jm_page_raw:$photoId:$filename"

        internal fun normalizeMediaPath(pathOrUrl: String): String {
            if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
                return runCatching {
                    val uri = URI(pathOrUrl)
                    val path = uri.path.orEmpty().trimStart('/')
                    if (path.isNotEmpty()) path else pathOrUrl
                }.getOrDefault(pathOrUrl)
            }
            return pathOrUrl.trimStart('/').substringBefore('?').substringBefore('#')
        }

        internal fun looksLikeNonImagePayload(bytes: ByteArray): Boolean {
            if (bytes.isEmpty()) return true
            val sampleLen = minOf(bytes.size, 64)
            val prefix = String(bytes, 0, sampleLen, Charsets.ISO_8859_1)
                .trimStart { it == ' ' || it == '\t' || it == '\r' || it == '\n' || it == '\uFEFF' }
                .lowercase()
            return prefix.startsWith("<!doctype") ||
                prefix.startsWith("<html") ||
                prefix.startsWith("<?xml") ||
                prefix.startsWith("{\"") ||
                prefix.startsWith("[{")
        }
    }
}
