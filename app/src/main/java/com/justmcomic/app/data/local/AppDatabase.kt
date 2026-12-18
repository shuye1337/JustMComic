package com.justmcomic.app.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.justmcomic.app.data.model.DownloadStatus
import com.justmcomic.app.data.model.OfflineAlbumRecord
import com.justmcomic.app.data.model.OfflineAlbumWithChapters
import com.justmcomic.app.data.model.OfflineChapterRecord
import com.justmcomic.app.data.model.OfflinePageRecord
import com.justmcomic.app.data.model.ReadingHistoryRecord
import com.justmcomic.app.data.model.SearchHistoryRecord
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AppDatabase(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DATABASE_VERSION,
) {
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE reading_history (
                album_id TEXT PRIMARY KEY,
                album_title TEXT NOT NULL,
                author TEXT NOT NULL,
                photo_id TEXT NOT NULL,
                chapter_title TEXT NOT NULL,
                chapter_index INTEGER NOT NULL,
                page_index INTEGER NOT NULL,
                total_pages INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE search_history (
                query TEXT PRIMARY KEY,
                target_name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE offline_albums (
                album_id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                author TEXT NOT NULL,
                tags_json TEXT NOT NULL,
                description TEXT NOT NULL,
                cover_local_path TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE offline_chapters (
                photo_id TEXT PRIMARY KEY,
                album_id TEXT NOT NULL,
                sort_order INTEGER NOT NULL,
                title TEXT NOT NULL,
                scramble_id TEXT NOT NULL,
                page_count INTEGER NOT NULL,
                status TEXT NOT NULL,
                downloaded_pages INTEGER NOT NULL,
                local_dir TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE offline_pages (
                photo_id TEXT NOT NULL,
                page_index INTEGER NOT NULL,
                file_name TEXT NOT NULL,
                local_path TEXT NOT NULL,
                PRIMARY KEY (photo_id, page_index)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_reading_history_updated ON reading_history(updated_at DESC)")
        db.execSQL("CREATE INDEX idx_search_history_created ON search_history(created_at DESC)")
        db.execSQL("CREATE INDEX idx_offline_chapters_album ON offline_chapters(album_id, sort_order)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ==================== Reading History ====================

    @Synchronized
    fun upsertReadingHistory(record: ReadingHistoryRecord) {
        val values = ContentValues().apply {
            put("album_id", record.albumId)
            put("album_title", record.albumTitle)
            put("author", record.author)
            put("photo_id", record.photoId)
            put("chapter_title", record.chapterTitle)
            put("chapter_index", record.chapterIndex)
            put("page_index", record.pageIndex)
            put("total_pages", record.totalPages)
            put("updated_at", record.updatedAtMillis)
        }
        writableDatabase.insertWithOnConflict(
            "reading_history",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun getReadingHistory(): List<ReadingHistoryRecord> {
        val result = mutableListOf<ReadingHistoryRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM reading_history ORDER BY updated_at DESC",
            null,
        ).use { c ->
            val idxAlbum = c.getColumnIndexOrThrow("album_id")
            val idxTitle = c.getColumnIndexOrThrow("album_title")
            val idxAuthor = c.getColumnIndexOrThrow("author")
            val idxPhoto = c.getColumnIndexOrThrow("photo_id")
            val idxChapTitle = c.getColumnIndexOrThrow("chapter_title")
            val idxChapIdx = c.getColumnIndexOrThrow("chapter_index")
            val idxPageIdx = c.getColumnIndexOrThrow("page_index")
            val idxTotal = c.getColumnIndexOrThrow("total_pages")
            val idxUpdated = c.getColumnIndexOrThrow("updated_at")
            while (c.moveToNext()) {
                result.add(
                    ReadingHistoryRecord(
                        albumId = c.getString(idxAlbum),
                        albumTitle = c.getString(idxTitle),
                        author = c.getString(idxAuthor),
                        photoId = c.getString(idxPhoto),
                        chapterTitle = c.getString(idxChapTitle),
                        chapterIndex = c.getInt(idxChapIdx),
                        pageIndex = c.getInt(idxPageIdx),
                        totalPages = c.getInt(idxTotal),
                        updatedAtMillis = c.getLong(idxUpdated),
                    )
                )
            }
        }
        return result
    }

    @Synchronized
    fun deleteReadingHistory(albumId: String) {
        writableDatabase.delete("reading_history", "album_id = ?", arrayOf(albumId))
    }

    @Synchronized
    fun clearReadingHistory() {
        writableDatabase.delete("reading_history", null, null)
    }

    // ==================== Search History ====================

    @Synchronized
    fun upsertSearchHistory(record: SearchHistoryRecord) {
        val values = ContentValues().apply {
            put("query", record.query)
            put("target_name", record.targetName)
            put("created_at", record.createdAtMillis)
        }
        writableDatabase.insertWithOnConflict(
            "search_history",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun getSearchHistory(limit: Int = 30): List<SearchHistoryRecord> {
        val result = mutableListOf<SearchHistoryRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM search_history ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            val idxQ = c.getColumnIndexOrThrow("query")
            val idxT = c.getColumnIndexOrThrow("target_name")
            val idxC = c.getColumnIndexOrThrow("created_at")
            while (c.moveToNext()) {
                result.add(
                    SearchHistoryRecord(
                        query = c.getString(idxQ),
                        targetName = c.getString(idxT),
                        createdAtMillis = c.getLong(idxC),
                    )
                )
            }
        }
        return result
    }

    @Synchronized
    fun deleteSearchHistory(query: String) {
        writableDatabase.delete("search_history", "query = ?", arrayOf(query))
    }

    @Synchronized
    fun clearSearchHistory() {
        writableDatabase.delete("search_history", null, null)
    }

    // ==================== Offline Downloads ====================

    @Synchronized
    fun upsertOfflineAlbum(album: OfflineAlbumRecord) {
        val values = ContentValues().apply {
            put("album_id", album.albumId)
            put("title", album.title)
            put("author", album.author)
            put("tags_json", json.encodeToString(album.tags))
            put("description", album.description)
            put("cover_local_path", album.coverLocalPath)
            put("updated_at", album.updatedAtMillis)
        }
        writableDatabase.insertWithOnConflict(
            "offline_albums",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun upsertOfflineChapter(chapter: OfflineChapterRecord) {
        val values = ContentValues().apply {
            put("photo_id", chapter.photoId)
            put("album_id", chapter.albumId)
            put("sort_order", chapter.sortOrder)
            put("title", chapter.title)
            put("scramble_id", chapter.scrambleId)
            put("page_count", chapter.pageCount)
            put("status", chapter.status.name)
            put("downloaded_pages", chapter.downloadedPages)
            put("local_dir", chapter.localDir)
            put("updated_at", chapter.updatedAtMillis)
        }
        writableDatabase.insertWithOnConflict(
            "offline_chapters",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun upsertOfflinePage(page: OfflinePageRecord) {
        val values = ContentValues().apply {
            put("photo_id", page.photoId)
            put("page_index", page.pageIndex)
            put("file_name", page.fileName)
            put("local_path", page.localPath)
        }
        writableDatabase.insertWithOnConflict(
            "offline_pages",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    fun getOfflineAlbumsWithChapters(): List<OfflineAlbumWithChapters> {
        val albums = mutableListOf<OfflineAlbumRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM offline_albums ORDER BY updated_at DESC",
            null,
        ).use { c ->
            val idxId = c.getColumnIndexOrThrow("album_id")
            val idxTitle = c.getColumnIndexOrThrow("title")
            val idxAuthor = c.getColumnIndexOrThrow("author")
            val idxTags = c.getColumnIndexOrThrow("tags_json")
            val idxDesc = c.getColumnIndexOrThrow("description")
            val idxCover = c.getColumnIndexOrThrow("cover_local_path")
            val idxUpdated = c.getColumnIndexOrThrow("updated_at")
            while (c.moveToNext()) {
                val tags = runCatching {
                    json.decodeFromString<List<String>>(c.getString(idxTags))
                }.getOrDefault(emptyList())
                albums.add(
                    OfflineAlbumRecord(
                        albumId = c.getString(idxId),
                        title = c.getString(idxTitle),
                        author = c.getString(idxAuthor),
                        tags = tags,
                        description = c.getString(idxDesc),
                        coverLocalPath = c.getString(idxCover),
                        updatedAtMillis = c.getLong(idxUpdated),
                    )
                )
            }
        }
        val chaptersByAlbum = getAllOfflineChapters().groupBy { it.albumId }
        return albums.mapNotNull { album ->
            val chs = chaptersByAlbum[album.albumId].orEmpty()
            if (chs.isEmpty()) null else OfflineAlbumWithChapters(album, chs)
        }
    }

    @Synchronized
    fun getAllOfflineChapters(): List<OfflineChapterRecord> {
        val list = mutableListOf<OfflineChapterRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM offline_chapters ORDER BY sort_order ASC, updated_at ASC",
            null,
        ).use { c ->
            val idxPhoto = c.getColumnIndexOrThrow("photo_id")
            val idxAlbum = c.getColumnIndexOrThrow("album_id")
            val idxSort = c.getColumnIndexOrThrow("sort_order")
            val idxTitle = c.getColumnIndexOrThrow("title")
            val idxScramble = c.getColumnIndexOrThrow("scramble_id")
            val idxPageCount = c.getColumnIndexOrThrow("page_count")
            val idxStatus = c.getColumnIndexOrThrow("status")
            val idxDownloaded = c.getColumnIndexOrThrow("downloaded_pages")
            val idxDir = c.getColumnIndexOrThrow("local_dir")
            val idxUpdated = c.getColumnIndexOrThrow("updated_at")
            while (c.moveToNext()) {
                val status = runCatching {
                    DownloadStatus.valueOf(c.getString(idxStatus))
                }.getOrDefault(DownloadStatus.FAILED)
                list.add(
                    OfflineChapterRecord(
                        photoId = c.getString(idxPhoto),
                        albumId = c.getString(idxAlbum),
                        sortOrder = c.getInt(idxSort),
                        title = c.getString(idxTitle),
                        scrambleId = c.getString(idxScramble),
                        pageCount = c.getInt(idxPageCount),
                        status = status,
                        downloadedPages = c.getInt(idxDownloaded),
                        localDir = c.getString(idxDir),
                        updatedAtMillis = c.getLong(idxUpdated),
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun getOfflinePages(photoId: String): List<OfflinePageRecord> {
        val list = mutableListOf<OfflinePageRecord>()
        readableDatabase.rawQuery(
            "SELECT * FROM offline_pages WHERE photo_id = ? ORDER BY page_index ASC",
            arrayOf(photoId),
        ).use { c ->
            val idxPhoto = c.getColumnIndexOrThrow("photo_id")
            val idxPage = c.getColumnIndexOrThrow("page_index")
            val idxName = c.getColumnIndexOrThrow("file_name")
            val idxPath = c.getColumnIndexOrThrow("local_path")
            while (c.moveToNext()) {
                list.add(
                    OfflinePageRecord(
                        photoId = c.getString(idxPhoto),
                        pageIndex = c.getInt(idxPage),
                        fileName = c.getString(idxName),
                        localPath = c.getString(idxPath),
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun deleteOfflineChapter(photoId: String) {
        writableDatabase.delete("offline_pages", "photo_id = ?", arrayOf(photoId))
        writableDatabase.delete("offline_chapters", "photo_id = ?", arrayOf(photoId))
    }

    @Synchronized
    fun deleteOfflineAlbum(albumId: String) {
        val chapters = getAllOfflineChapters().filter { it.albumId == albumId }
        for (ch in chapters) {
            writableDatabase.delete("offline_pages", "photo_id = ?", arrayOf(ch.photoId))
        }
        writableDatabase.delete("offline_chapters", "album_id = ?", arrayOf(albumId))
        writableDatabase.delete("offline_albums", "album_id = ?", arrayOf(albumId))
    }

    @Synchronized
    fun clearAllOffline() {
        writableDatabase.delete("offline_pages", null, null)
        writableDatabase.delete("offline_chapters", null, null)
        writableDatabase.delete("offline_albums", null, null)
    }

    companion object {
        private const val DATABASE_NAME = "justmcomic.db"
        private const val DATABASE_VERSION = 1
    }
}
