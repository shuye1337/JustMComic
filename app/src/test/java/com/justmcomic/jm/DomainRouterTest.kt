package com.justmcomic.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainRouterTest {

    @Test
    fun `API selection picks lowest EMA latency healthy node and cools down failures with recovery`() {
        var nowMs = 1_000L
        val router = DomainRouter(
            initialDomains = listOf("a.test", "b.test", "c.test"),
            initialImageDomains = emptyList(),
            clockMs = { nowMs },
        )

        router.recordResult("a.test", latencyMs = 300L, isImage = false, success = true)
        router.recordResult("b.test", latencyMs = 100L, isImage = false, success = true)
        assertEquals("b.test", router.selectDomain(router.getDomains(), isImage = false))

        // Fail b.test once -> cools down for 15s, a.test takes over
        router.recordResult("b.test", latencyMs = null, isImage = false, success = false)
        assertEquals("a.test", router.selectDomain(router.getDomains(), isImage = false))
        assertEquals(1, router.getFailCounts(isImage = false)["b.test"])

        // Advance past 15s cooldown -> b.test exits cooldown (half-open) and wins with faster EMA
        nowMs += 15_001L
        assertEquals("b.test", router.selectDomain(router.getDomains(), isImage = false))

        // Success clears failure counter
        router.recordResult("b.test", latencyMs = 90L, isImage = false, success = true)
        assertNull(router.getFailCounts(isImage = false)["b.test"])
    }

    @Test
    fun `Image Top-K round-robins across close healthy nodes and skips slow and cooling nodes`() {
        val router = DomainRouter(
            initialDomains = emptyList(),
            initialImageDomains = listOf("cdn1", "cdn2", "cdn3", "cdn-slow", "cdn-dead"),
            imageTopK = 3,
            clockMs = { 10_000L },
        )

        router.recordResult("cdn1", latencyMs = 100L, isImage = true, success = true)
        router.recordResult("cdn2", latencyMs = 120L, isImage = true, success = true)
        router.recordResult("cdn3", latencyMs = 180L, isImage = true, success = true)
        router.recordResult("cdn-slow", latencyMs = 900L, isImage = true, success = true)
        router.recordResult("cdn-dead", latencyMs = null, isImage = true, success = false)

        val picked = (0 until 9).map {
            router.selectDomain(router.getImageDomains(), isImage = true)
        }
        assertTrue(picked.all { it in setOf("cdn1", "cdn2", "cdn3") })
        assertEquals(setOf("cdn1", "cdn2", "cdn3"), picked.toSet())
        val alt = router.selectAlternateDomain(router.getImageDomains(), isImage = true, exclude = setOf("cdn1"))
        assertTrue(alt in setOf("cdn2", "cdn3"))
    }

    @Test
    fun `resetPenalties clears cooldowns and latencies while preserving domain lists`() {
        val router = DomainRouter(
            initialDomains = listOf("api1", "api2"),
            initialImageDomains = listOf("img1", "img2"),
            clockMs = { 5_000L },
        )
        router.recordResult("api1", latencyMs = 400L, isImage = false, success = true)
        router.recordResult("api2", latencyMs = null, isImage = false, success = false)
        router.recordResult("img1", latencyMs = 200L, isImage = true, success = true)

        router.resetPenalties()
        assertEquals(listOf("api1", "api2"), router.getDomains())
        assertEquals(listOf("img1", "img2"), router.getImageDomains())
        assertTrue(router.getLatencies(isImage = false).isEmpty())
        assertTrue(router.getFailCounts(isImage = false).isEmpty())
        assertTrue(router.getLatencies(isImage = true).isEmpty())
    }

    @Test
    fun `snapshot export and import round-trips domains and latencies`() {
        val source = DomainRouter(
            initialDomains = listOf("api-fast", "api-slow"),
            initialImageDomains = listOf("img-fast", "img-slow"),
            clockMs = { 10_000L },
        )
        source.recordResult("api-fast", latencyMs = 55L, isImage = false, success = true)
        source.recordResult("img-fast", latencyMs = 88L, isImage = true, success = true)

        val snapshot = source.exportSnapshot()
        val restored = DomainRouter(
            initialDomains = listOf("fallback"),
            initialImageDomains = listOf("img-fallback"),
            clockMs = { 20_000L },
        )
        restored.importSnapshot(snapshot)

        assertEquals(listOf("api-fast", "api-slow"), restored.getDomains())
        assertEquals(listOf("img-fast", "img-slow"), restored.getImageDomains())
        assertEquals(55L, restored.getLatencies(isImage = false)["api-fast"])
        assertEquals(88L, restored.getLatencies(isImage = true)["img-fast"])
        assertNotEquals("fallback", restored.getDomains().first())
    }
}
