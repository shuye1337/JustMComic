package com.justmcomic.app

import com.justmcomic.app.data.image.JmImageDiskStore
import com.justmcomic.app.data.image.RawByteDiskCache
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private class InMemoryRawByteDiskCache : RawByteDiskCache {
    val map = ConcurrentHashMap<String, ByteArray>()

    override fun read(key: String): ByteArray? = map[key]
    override fun write(key: String, bytes: ByteArray) {
        map[key] = bytes.copyOf()
    }
    override fun remove(key: String) {
        map.remove(key)
    }
}

class JmImageDiskStoreTest {

    @Test
    fun `domain-independent keys normalize direct CDN URLs`() {
        val k1 = JmImageDiskStore.coverKey("123", "_3x4", "https://cdn-a.example.com/media/albums/123_3x4.jpg?v=1")
        val k2 = JmImageDiskStore.coverKey("123", "_3x4", "https://cdn-b.example.net/media/albums/123_3x4.jpg?v=2")
        assertEquals(k1, k2)
        assertEquals("jm_page_raw:450001:00001.webp", JmImageDiskStore.pageKey("450001", "00001.webp"))
    }

    @Test
    fun `getOrFetchRawBytes caches lossless bytes and deduplicates concurrent fetches`() = runTest {
        val backend = InMemoryRawByteDiskCache()
        val store = JmImageDiskStore(backend)
        val fetches = AtomicInteger(0)
        val sampleBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

        val key = JmImageDiskStore.pageKey("450001", "00001.jpg")
        val results = (1..4).map {
            async {
                store.getOrFetchRawBytes(key) {
                    fetches.incrementAndGet()
                    delay(40)
                    sampleBytes
                }
            }
        }.awaitAll()

        assertEquals(1, fetches.get())
        assertEquals(1, results.count { !it.second })
        assertEquals(3, results.count { it.second })
        assertArrayEquals(sampleBytes, store.readCachedRawBytes(key))
        assertFalse(store.prefetchRawToDisk(key) { error("Should hit disk cache") })
    }

    @Test
    fun `non-image payloads are rejected and corrupt cached entries are evicted`() = runTest {
        val backend = InMemoryRawByteDiskCache()
        val store = JmImageDiskStore(backend)
        val key = JmImageDiskStore.pageKey("450001", "00002.webp")

        try {
            store.getOrFetchRawBytes(key) {
                "<!DOCTYPE html><html>blocked</html>".toByteArray(Charsets.UTF_8)
            }
            fail("Expected IllegalArgumentException for HTML payload")
        } catch (_: IllegalArgumentException) {
        }
        assertNull(backend.read(key))

        // Simulate corrupt HTML written externally -> readCachedRawBytes removes it
        backend.write(key, """{"error":"bad"}""".toByteArray(Charsets.UTF_8))
        assertNull(store.readCachedRawBytes(key))
        assertTrue(backend.map.isEmpty())
    }
}
