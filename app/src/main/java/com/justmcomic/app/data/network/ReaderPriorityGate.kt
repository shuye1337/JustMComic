package com.justmcomic.app.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coordinates foreground reader image priority over speculative preloads and offline downloads
 * so visible comic pages are never starved behind background transfers.
 */
class ReaderPriorityGate(
    maxConcurrentPreloads: Int = 3,
) {
    private val activeForeground = AtomicInteger(0)
    private val _activeCount = MutableStateFlow(0)
    private val preloadSemaphore = Semaphore(maxConcurrentPreloads)

    suspend fun <T> withForeground(block: suspend () -> T): T {
        val afterInc = activeForeground.incrementAndGet()
        _activeCount.value = afterInc
        try {
            return block()
        } finally {
            val afterDec = activeForeground.decrementAndGet().coerceAtLeast(0)
            _activeCount.value = afterDec
        }
    }

    suspend fun awaitIdle(maxWaitMs: Long = 1_500L) {
        if (activeForeground.get() <= 0) return
        withTimeoutOrNull(maxWaitMs) {
            _activeCount.first { it <= 0 }
        }
    }

    suspend fun <T> withPreloadSlot(maxWaitMs: Long = 1_200L, block: suspend () -> T): T {
        return preloadSemaphore.withPermit {
            awaitIdle(maxWaitMs)
            block()
        }
    }
}
