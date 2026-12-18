package com.justmcomic.app.data.repository

import com.justmcomic.app.data.local.AppDatabase
import com.justmcomic.app.data.model.SearchHistoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class SearchHistoryRepository(
    private val database: AppDatabase,
) {
    private val _history = MutableStateFlow(database.getSearchHistory())
    val history: StateFlow<List<SearchHistoryRecord>> = _history.asStateFlow()

    suspend fun add(query: String, targetName: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        withContext(Dispatchers.IO) {
            database.upsertSearchHistory(
                SearchHistoryRecord(
                    query = trimmed,
                    targetName = targetName,
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            _history.value = database.getSearchHistory()
        }
    }

    suspend fun delete(query: String) {
        withContext(Dispatchers.IO) {
            database.deleteSearchHistory(query)
            _history.value = database.getSearchHistory()
        }
    }

    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            database.clearSearchHistory()
            _history.value = emptyList()
        }
    }
}
