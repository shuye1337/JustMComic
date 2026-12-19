package com.justmcomic.jm

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class JmResponseCacheTest {

    @Test
    fun `cache respects LRU eviction and TTL expiration and forceRefresh`() = runTest {
        var nowMs = 0L
        val cache = JmResponseCache(maxEntries = 2, clockMs = { nowMs })
        val calls = AtomicInteger(0)

        val v1 = cache.getOrLoad("k1", JmCacheTier.SEARCH) { "v1-${calls.incrementAndGet()}" }
        val v1Hit = cache.getOrLoad("k1", JmCacheTier.SEARCH) { "v1-${calls.incrementAndGet()}" }
        assertEquals(v1, v1Hit)
        assertEquals(1, calls.get())

        // forceRefresh bypasses cached entry and overwrites it
        val v1Fresh = cache.getOrLoad("k1", JmCacheTier.SEARCH, forceRefresh = true) {
            "v1-${calls.incrementAndGet()}"
        }
        assertEquals("v1-2", v1Fresh)
        assertEquals(2, calls.get())

        // LRU eviction: touch k2, then touch k1 (k1 becomes most recent), add k3 -> k2 evicted
        cache.getOrLoad("k2", JmCacheTier.LIST) { "v2-${calls.incrementAndGet()}" }
        cache.getOrLoad("k1", JmCacheTier.SEARCH) { "should-hit" }
        cache.getOrLoad("k3", JmCacheTier.LIST) { "v3-${calls.incrementAndGet()}" }
        assertEquals(2, cache.size())
        assertEquals("v1-2", cache.getIfFresh<String>("k1"))
        assertEquals(null, cache.getIfFresh<String>("k2"))

        // Advance past SEARCH TTL (3 min) but before LIST TTL (5 min)
        nowMs += 3L * 60_000L + 1L
        assertEquals(null, cache.getIfFresh<String>("k1"))
        assertEquals("v3-4", cache.getIfFresh<String>("k3"))
    }

    @Test
    fun `Single-Flight deduplicates concurrent loads and does not cache failures`() = runTest {
        val cache = JmResponseCache(maxEntries = 10)
        val calls = AtomicInteger(0)

        val results = (1..5).map {
            async {
                cache.getOrLoad("shared", JmCacheTier.DETAIL) {
                    val n = calls.incrementAndGet()
                    delay(50)
                    "res-$n"
                }
            }
        }.awaitAll()

        assertEquals(1, calls.get())
        assertEquals(List(5) { "res-1" }, results)

        // Failure is not cached
        val failCalls = AtomicInteger(0)
        try {
            cache.getOrLoad("flaky", JmCacheTier.DETAIL) {
                failCalls.incrementAndGet()
                throw IllegalStateException("boom")
            }
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
        val recovered = cache.getOrLoad("flaky", JmCacheTier.DETAIL) {
            "ok-${failCalls.incrementAndGet()}"
        }
        assertEquals("ok-2", recovered)
    }
}
