package com.justmcomic.app.ui.navigation

import com.justmcomic.jm.JmSearchTarget
import kotlinx.serialization.Serializable

@Serializable
object DiscoverRoute

@Serializable
object BookshelfRoute

@Serializable
object ProfileRoute

@Serializable
data class SearchRoute(
    val initialQuery: String = "",
    val initialTarget: String = JmSearchTarget.SITE.name,
    val initialNovelMode: Boolean = false,
)

@Serializable
data class PromoteListRoute(
    val promoteId: String,
    val title: String,
)

@Serializable
data class AlbumDetailRoute(
    val albumId: String,
    val previewTitle: String = "",
    val previewAuthor: String = "",
)

@Serializable
data class ReaderRoute(
    val photoId: String,
    val albumId: String,
    val startPage: Int = 0,
    val offlineOnly: Boolean = false,
)

@Serializable
object LoginRoute

@Serializable
object DailyCheckinRoute

@Serializable
object ForumRoute

@Serializable
object SettingsRoute

@Serializable
data class OfflineAlbumDetailRoute(
    val albumId: String,
)

@Serializable
data class NovelDetailRoute(
    val novelId: String,
    val previewTitle: String = "",
    val previewAuthor: String = "",
    val previewCover: String = "",
)

@Serializable
data class NovelReaderRoute(
    val ncid: String,
    val novelId: String,
    val novelTitle: String = "",
    val chapterTitle: String = "",
)

@Serializable
object FavoriteTagsRoute
