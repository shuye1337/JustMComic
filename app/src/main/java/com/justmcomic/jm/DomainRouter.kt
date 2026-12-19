package com.justmcomic.jm

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Snapshot of discovered domains and EMA latency metrics suitable for persistence across launches.
 */
data class DomainRouteSnapshot(
    val domains: List<String>,
    val imageDomains: List<String>,
    val domainLatencies: Map<String, Long>,
    val imageDomainLatencies: Map<String, Long>,
)

/**
 * Health metrics for a single API or image CDN domain.
 */
data class DomainHealth(
    val consecutiveFailures: Int = 0,
    val lastFailureAtMs: Long = 0L,
    val cooldownUntilMs: Long = 0L,
    val emaLatencyMs: Long? = null,
    val lastSuccessAtMs: Long = 0L,
) {
    fun isCoolingDown(nowMs: Long): Boolean = cooldownUntilMs > nowMs
}

/**
 * Manages API and image CDN domain ordering, TTFB EMA tracking, exponential failure cooldowns
 * (half-open recovery), and Top-K round-robin image CDN distribution.
 */
class DomainRouter(
    initialDomains: List<String>,
    initialImageDomains: List<String>,
    private val imageTopK: Int = 3,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val listLock = ReentrantLock()
    private val domains: MutableList<String> = initialDomains.toMutableList()
    private val imageDomains: MutableList<String> = initialImageDomains.toMutableList()

    private val apiHealth = ConcurrentHashMap<String, DomainHealth>()
    private val imageHealth = ConcurrentHashMap<String, DomainHealth>()
    private val imageRoundRobin = AtomicInteger(0)

    fun getDomains(): List<String> = listLock.withLock { domains.toList() }

    fun setDomains(newDomains: List<String>) {
        val cleaned = newDomains.map { JmTextParser.parseToJmDomain(it) }.filter { it.isNotEmpty() }.distinct()
        listLock.withLock {
            domains.clear()
            domains.addAll(cleaned)
        }
    }

    fun getImageDomains(): List<String> = listLock.withLock { imageDomains.toList() }

    fun setImageDomains(newDomains: List<String>) {
        val cleaned = newDomains.map { JmTextParser.parseToJmDomain(it) }.filter { it.isNotEmpty() }.distinct()
        listLock.withLock {
            imageDomains.clear()
            imageDomains.addAll(cleaned)
        }
    }

    fun registerImageDomainFirst(imgHost: String?): String? {
        if (imgHost.isNullOrBlank()) return null
        val domain = JmTextParser.parseToJmDomain(imgHost)
        if (domain.isEmpty()) return null
        listLock.withLock {
            if (imageDomains.firstOrNull() != domain) {
                imageDomains.remove(domain)
                imageDomains.add(0, domain)
            }
        }
        return domain
    }

    fun getLatencies(isImage: Boolean): Map<String, Long> {
        val source = if (isImage) imageHealth else apiHealth
        val result = LinkedHashMap<String, Long>()
        for ((domain, health) in source) {
            health.emaLatencyMs?.let { result[domain] = it }
        }
        return result
    }

    fun getFailCounts(isImage: Boolean): Map<String, Int> {
        val source = if (isImage) imageHealth else apiHealth
        val result = LinkedHashMap<String, Int>()
        for ((domain, health) in source) {
            if (health.consecutiveFailures > 0) {
                result[domain] = health.consecutiveFailures
            }
        }
        return result
    }

    fun recordResult(
        domain: String,
        latencyMs: Long?,
        isImage: Boolean,
        success: Boolean,
    ) {
        val targetMap = if (isImage) imageHealth else apiHealth
        val now = clockMs()
        targetMap.compute(domain) { _, prev ->
            val current = prev ?: DomainHealth()
            if (success) {
                val updatedEma = when {
                    latencyMs == null -> current.emaLatencyMs
                    current.emaLatencyMs == null -> latencyMs.coerceAtLeast(1L)
                    else -> ((current.emaLatencyMs * 6L + latencyMs.coerceAtLeast(1L) * 4L) / 10L)
                        .coerceAtLeast(1L)
                }
                DomainHealth(
                    consecutiveFailures = 0,
                    lastFailureAtMs = current.lastFailureAtMs,
                    cooldownUntilMs = 0L,
                    emaLatencyMs = updatedEma,
                    lastSuccessAtMs = now,
                )
            } else {
                val nextFailures = current.consecutiveFailures + 1
                current.copy(
                    consecutiveFailures = nextFailures,
                    lastFailureAtMs = now,
                    cooldownUntilMs = now + cooldownDurationMs(nextFailures),
                )
            }
        }
    }

    /**
     * Picks the best next candidate domain, avoiding [exclude] when alternatives exist.
     * - API domains stick to the lowest-TTFB healthy node to maximize connection reuse.
     * - Image CDN domains round-robin across up to [imageTopK] healthy fast nodes to avoid
     *   per-node rate limiting while keeping TLS/HTTP2 connections warm.
     */
    fun selectDomain(
        candidates: List<String>,
        isImage: Boolean,
        exclude: Set<String> = emptySet(),
    ): String {
        require(candidates.isNotEmpty()) { "candidates must not be empty" }
        val healthMap = if (isImage) imageHealth else apiHealth
        val now = clockMs()

        val filtered = if (exclude.isEmpty()) candidates else candidates.filterNot { it in exclude }
        val pool = filtered.ifEmpty { candidates }
        if (pool.size == 1) return pool[0]

        val healthy = pool.filter { !(healthMap[it]?.isCoolingDown(now) ?: false) }
        if (healthy.isEmpty()) {
            return pool.minWith(
                compareBy<String>(
                    { healthMap[it]?.cooldownUntilMs ?: 0L },
                    { healthMap[it]?.consecutiveFailures ?: 0 },
                    { healthMap[it]?.emaLatencyMs ?: Long.MAX_VALUE },
                )
            )
        }

        if (!isImage) {
            return healthy.minBy { healthMap[it]?.emaLatencyMs ?: Long.MAX_VALUE }
        }

        val bestLatency = healthy.mapNotNull { healthMap[it]?.emaLatencyMs }.minOrNull()
        val topPool = if (bestLatency == null) {
            healthy.take(imageTopK)
        } else {
            val threshold = maxOf((bestLatency * 16L) / 10L, bestLatency + 250L)
            healthy
                .filter {
                    val lat = healthMap[it]?.emaLatencyMs
                    lat == null || lat <= threshold
                }
                .sortedBy { healthMap[it]?.emaLatencyMs ?: Long.MAX_VALUE }
                .take(imageTopK)
        }

        if (topPool.size == 1) return topPool[0]
        val index = (imageRoundRobin.getAndIncrement() and Int.MAX_VALUE) % topPool.size
        return topPool[index]
    }

    /**
     * Picks the best secondary domain for hedging/failover, returning `null` if no distinct
     * candidate remains.
     */
    fun selectAlternateDomain(
        candidates: List<String>,
        isImage: Boolean,
        exclude: Set<String>,
    ): String? {
        val remaining = candidates.filterNot { it in exclude }
        if (remaining.isEmpty()) return null
        return selectDomain(remaining, isImage = isImage, exclude = emptySet())
    }

    fun reorderByHealth(isImage: Boolean) {
        val healthMap = if (isImage) imageHealth else apiHealth
        val now = clockMs()
        listLock.withLock {
            val target = if (isImage) imageDomains else domains
            val sorted = target.sortedWith(
                compareBy<String>(
                    { if (healthMap[it]?.isCoolingDown(now) == true) 1 else 0 },
                    { if (healthMap[it]?.isCoolingDown(now) == true) healthMap[it]?.cooldownUntilMs ?: 0L else 0L },
                    { healthMap[it]?.emaLatencyMs ?: Long.MAX_VALUE },
                    { healthMap[it]?.consecutiveFailures ?: 0 },
                )
            )
            target.clear()
            target.addAll(sorted)
        }
    }

    /**
     * Clears stale failure cooldowns and latency metrics after a network switch while keeping
     * the discovered domain lists intact.
     */
    fun resetPenalties() {
        apiHealth.clear()
        imageHealth.clear()
    }

    fun exportSnapshot(): DomainRouteSnapshot = DomainRouteSnapshot(
        domains = getDomains(),
        imageDomains = getImageDomains(),
        domainLatencies = getLatencies(isImage = false),
        imageDomainLatencies = getLatencies(isImage = true),
    )

    fun importSnapshot(snapshot: DomainRouteSnapshot, overwriteDomains: Boolean = true) {
        if (overwriteDomains && snapshot.domains.isNotEmpty()) {
            setDomains(snapshot.domains)
        }
        if (overwriteDomains && snapshot.imageDomains.isNotEmpty()) {
            setImageDomains(snapshot.imageDomains)
        }
        val now = clockMs()
        for ((domain, latency) in snapshot.domainLatencies) {
            if (latency > 0L) {
                apiHealth[domain] = DomainHealth(emaLatencyMs = latency, lastSuccessAtMs = now)
            }
        }
        for ((domain, latency) in snapshot.imageDomainLatencies) {
            if (latency > 0L) {
                imageHealth[domain] = DomainHealth(emaLatencyMs = latency, lastSuccessAtMs = now)
            }
        }
    }

    companion object {
        internal fun cooldownDurationMs(consecutiveFailures: Int): Long = when {
            consecutiveFailures <= 1 -> 15_000L
            consecutiveFailures == 2 -> 45_000L
            consecutiveFailures == 3 -> 120_000L
            else -> 300_000L
        }
    }
}
