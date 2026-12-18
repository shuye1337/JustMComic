package com.justmcomic.app.data.repository

import com.justmcomic.app.data.local.AppDatabase
import com.justmcomic.app.data.model.ReadingHistoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class ReadingHistoryRepository(
    private val database: AppDatabase,
) {
    private val _history = MutableStateFlow(database.getReadingHistory())
    val history: StateFlow<List<ReadingHistoryRecord>> = _history.asStateFlow()

    fun findByAlbumId(albumId: String): ReadingHistoryRecord? =
        _history.value.firstOrNull { it.albumId == albumId }

    suspend fun recordProgress(record: ReadingHistoryRecord) {
        withContext(Dispatchers.IO) {
            database.upsertReadingHistory(record)
            _history.value = database.getReadingHistory()
        }
    }

    suspend fun delete(albumId: String) {
        withContext(Dispatchers.IO) {
            database.deleteReadingHistory(albumId)
            _history.value = database.getReadingHistory()
        }
    }

    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            database.clearReadingHistory()
            _history.value = emptyList()
        }
    }
}
