package com.justmcomic.app.core

import android.content.Context
import coil.ImageLoader
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.image.buildJmImageLoader
import com.justmcomic.app.data.local.AppDatabase
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.data.repository.SearchHistoryRepository
import com.justmcomic.app.data.repository.SettingsRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository = SettingsRepository(appContext)
    val authSessionRepository = AuthSessionRepository(appContext)
    val jmClientManager = JmClientManager(settingsRepository, authSessionRepository)
    val appDatabase = AppDatabase(appContext)
    val readingHistoryRepository = ReadingHistoryRepository(appDatabase)
    val searchHistoryRepository = SearchHistoryRepository(appDatabase)
    val offlineDownloadManager = OfflineDownloadManager(
        context = appContext,
        database = appDatabase,
        clientManager = jmClientManager,
    )
    val imageLoader: ImageLoader = buildJmImageLoader(
        context = appContext,
        clientManager = jmClientManager,
    )
}
