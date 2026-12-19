package com.justmcomic.app.core

import android.content.Context
import coil.ImageLoader
import com.justmcomic.app.data.download.OfflineDownloadManager
import com.justmcomic.app.data.image.JmImageDiskStore
import com.justmcomic.app.data.image.buildJmImagePipeline
import com.justmcomic.app.data.local.AppDatabase
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.network.NetworkMonitor
import com.justmcomic.app.data.network.ReaderPriorityGate
import com.justmcomic.app.data.network.RoutePersistence
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.ReadingHistoryRepository
import com.justmcomic.app.data.repository.SearchHistoryRepository
import com.justmcomic.app.data.repository.SettingsRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository = SettingsRepository(appContext)
    val authSessionRepository = AuthSessionRepository(appContext)
    val routePersistence = RoutePersistence(appContext)
    val networkMonitor = NetworkMonitor(appContext)
    val readerPriorityGate = ReaderPriorityGate()
    val jmClientManager = JmClientManager(
        settingsRepository = settingsRepository,
        authSessionRepository = authSessionRepository,
        routePersistence = routePersistence,
        networkMonitor = networkMonitor,
    )
    val appDatabase = AppDatabase(appContext)
    val readingHistoryRepository = ReadingHistoryRepository(appDatabase)
    val searchHistoryRepository = SearchHistoryRepository(appDatabase)
    private val imagePipeline = buildJmImagePipeline(
        context = appContext,
        clientManager = jmClientManager,
        priorityGate = readerPriorityGate,
    )
    val imageLoader: ImageLoader = imagePipeline.imageLoader
    val imageDiskStore: JmImageDiskStore = imagePipeline.diskStore
    val offlineDownloadManager = OfflineDownloadManager(
        context = appContext,
        database = appDatabase,
        clientManager = jmClientManager,
        imageDiskStore = imageDiskStore,
        priorityGate = readerPriorityGate,
    )
}
