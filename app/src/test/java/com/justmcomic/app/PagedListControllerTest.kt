package com.justmcomic.app

import com.justmcomic.app.ui.common.PagedListController
import com.justmcomic.app.ui.common.PagedPageResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PagedListControllerTest {

    @Test
    fun `zero-based paging loads consecutive pages and deduplicates items`() = runTest {
        val controller = PagedListController<String>(
            scope = this,
            startPageProvider = { 0 },
            itemKey = { it },
        ) { page, _ ->
            when (page) {
                0 -> PagedPageResult(items = listOf("a", "b"), hasMore = true, total = 3)
                1 -> PagedPageResult(items = listOf("b", "c"), hasMore = false, total = 3)
                else -> PagedPageResult(items = emptyList(), hasMore = false, total = 3)
            }
        }

        controller.ensureLoaded()
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), controller.state.value.items)
        assertTrue(controller.state.value.hasMore)
        assertEquals(1, controller.state.value.nextPage)

        controller.loadMore()
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), controller.state.value.items)
        assertFalse(controller.state.value.hasMore)
    }

    @Test
    fun `initial failure populates initialError and retry recovers`() = runTest {
        var shouldFail = true
        val refreshFlags = mutableListOf<Boolean>()
        val controller = PagedListController<String>(
            scope = this,
            startPageProvider = { 1 },
            itemKey = { it },
        ) { page, forceRefresh ->
            refreshFlags.add(forceRefresh)
            if (shouldFail) throw RuntimeException("network down")
            PagedPageResult(items = listOf("item-$page"), hasMore = false, total = 1)
        }

        controller.ensureLoaded()
        advanceUntilIdle()

        assertNotNull(controller.state.value.initialError)
        assertTrue(controller.state.value.items.isEmpty())

        shouldFail = false
        controller.refresh()
        advanceUntilIdle()

        assertNull(controller.state.value.initialError)
        assertEquals(listOf("item-1"), controller.state.value.items)
        assertEquals(listOf(false, true), refreshFlags)
    }
}
