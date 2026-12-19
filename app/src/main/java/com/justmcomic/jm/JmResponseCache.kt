package com.justmcomic.jm

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Tiered TTL durations for in-memory response caching.
 */
enum class JmCacheTier(val ttlMs: Long) {
    DETAIL(10L * 60_000L),
    LIST(5L * 60_000L),
    SEARCH(3L * 60_000L),
}

/**
 * Bounded LRU + TTL response cache with per-key Single-Flight deduplication.
 *
 * Uses per-key reference-counted mutexes so cancellation of one caller never cancels
 * another concurrent caller waiting for the same cache key.
 */
class JmResponseCache(
    private val maxEntries: Int = 200,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be >= 1, got $maxEntries" }
    }

    private data class CacheEntry(
        val value: Any,
        val expiresAtMs: Long,
    )

    private class KeyLock(
        val mutex: Mutex = Mutex(),
        var refCount: Int = 0,
    )

    private val mapLock = ReentrantLock()
    private val entries = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > maxEntries
    }
    private val keyLocks = HashMap<String, KeyLock>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getIfFresh(key: String): T? = mapLock.withLock {
        val entry = entries[key] ?: return@withLock null
        if (entry.expiresAtMs <= clockMs()) {
            entries.remove(key)
            return@withLock null
        }
        entry.value as? T
    }

    fun put(key: String, value: Any, ttlMs: Long) {
        if (ttlMs <= 0L) return
        val expiresAt = clockMs() + ttlMs
        mapLock.withLock {
            entries[key] = CacheEntry(value = value, expiresAtMs = expiresAt)
        }
    }

    suspend fun <T : Any> getOrLoad(
        key: String,
        tier: JmCacheTier,
        forceRefresh: Boolean = false,
        loader: suspend () -> T,
    ): T {
        if (!forceRefresh) {
            getIfFresh<T>(key)?.let { return it }
        }
        val keyLock = acquireKeyLock(key)
        try {
            keyLock.mutex.withLock {
                if (!forceRefresh) {
                    getIfFresh<T>(key)?.let { return it }
                }
                val loaded = loader()
                put(key, loaded, tier.ttlMs)
                return loaded
            }
        } finally {
            releaseKeyLock(key, keyLock)
        }
    }

    fun clear() {
        mapLock.withLock {
            entries.clear()
        }
    }

    fun size(): Int = mapLock.withLock { entries.size }

    private fun acquireKeyLock(key: String): KeyLock = mapLock.withLock {
        val lock = keyLocks.getOrPut(key) { KeyLock() }
        lock.refCount++
        lock
    }

    private fun releaseKeyLock(key: String, lock: KeyLock) {
        mapLock.withLock {
            lock.refCount--
            if (lock.refCount <= 0 && keyLocks[key] === lock) {
                keyLocks.remove(key)
            }
        }
    }
}
