package com.justmcomic.app.data.model

import kotlinx.serialization.Serializable
import java.net.InetSocketAddress
import java.net.Proxy

@Serializable
enum class ClientProtocolMode {
    API,
    HTML,
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

@Serializable
enum class ThemePalette {
    CORAL_ROSE,
    TEAL_BLUE,
    AMBER,
    GREEN,
    NEUTRAL,
}

@Serializable
enum class ReaderMode {
    VERTICAL_WEBTOON,
    PAGED_L2R,
    PAGED_R2L,
}

@Serializable
enum class ProxyType {
    DIRECT,
    HTTP,
    SOCKS,
}

@Serializable
enum class NetworkDispatchMode {
    BALANCED_HEDGED,
    LEGACY_SEQUENTIAL,
}

@Serializable
data class AppSettings(
    val clientMode: ClientProtocolMode = ClientProtocolMode.API,
    val customDomains: List<String> = emptyList(),
    val customImageDomains: List<String> = emptyList(),
    val proxyType: ProxyType = ProxyType.DIRECT,
    val proxyHost: String = "",
    val proxyPort: Int = 7890,
    val language: String = "TW",
    val enableClientCache: Boolean = true,
    val useDynamicColor: Boolean = true,
    val themePalette: ThemePalette = ThemePalette.CORAL_ROSE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useAmoledDark: Boolean = false,
    val defaultReaderMode: ReaderMode = ReaderMode.VERTICAL_WEBTOON,
    val volumeKeyTurnPage: Boolean = true,
    val keepScreenOn: Boolean = true,
    val webtoonPageSpacingDp: Int = 0,
    val showReaderStatusHud: Boolean = true,
    val readerBrightness: Float = -1f,
    val networkDispatchMode: NetworkDispatchMode = NetworkDispatchMode.BALANCED_HEDGED,
    val hasAcceptedDisclaimer: Boolean = false,
) {
    fun toJavaProxy(): Proxy? {
        if (proxyType == ProxyType.DIRECT) return null
        val host = proxyHost.trim()
        if (host.isEmpty() || proxyPort !in 1..65535) return null
        val type = when (proxyType) {
            ProxyType.HTTP -> Proxy.Type.HTTP
            ProxyType.SOCKS -> Proxy.Type.SOCKS
            ProxyType.DIRECT -> return null
        }
        return Proxy(type, InetSocketAddress(host, proxyPort))
    }
}

@Serializable
data class UserSession(
    val username: String,
    val uid: String? = null,
    val email: String? = null,
    val levelName: String? = null,
    val level: Int? = null,
    val expPercent: Int? = null,
    val exp: String? = null,
    val nextLevelExp: Int? = null,
    val coin: Int? = null,
    val albumFavorites: Int? = null,
    val albumFavoritesMax: Int? = null,
    val cookies: Map<String, String> = emptyMap(),
    val jwtToken: String? = null,
    val authUpdatedAtMillis: Long = 0L,
    val isExpired: Boolean = false,
)

@Serializable
data class SavedCredentials(
    val username: String,
    val password: String,
)

@Serializable
data class ReadingHistoryRecord(
    val albumId: String,
    val albumTitle: String,
    val author: String = "",
    val photoId: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val pageIndex: Int,
    val totalPages: Int,
    val updatedAtMillis: Long,
)

@Serializable
data class SearchHistoryRecord(
    val query: String,
    val targetName: String,
    val createdAtMillis: Long,
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
}

@Serializable
data class OfflineAlbumRecord(
    val albumId: String,
    val title: String,
    val author: String,
    val tags: List<String> = emptyList(),
    val description: String = "",
    val coverLocalPath: String? = null,
    val updatedAtMillis: Long,
)

@Serializable
data class OfflineChapterRecord(
    val photoId: String,
    val albumId: String,
    val sortOrder: Int,
    val title: String,
    val scrambleId: String,
    val pageCount: Int,
    val status: DownloadStatus,
    val downloadedPages: Int,
    val localDir: String,
    val updatedAtMillis: Long,
)

@Serializable
data class OfflinePageRecord(
    val photoId: String,
    val pageIndex: Int,
    val fileName: String,
    val localPath: String,
)

data class OfflineAlbumWithChapters(
    val album: OfflineAlbumRecord,
    val chapters: List<OfflineChapterRecord>,
)

data class DownloadTaskState(
    val photoId: String,
    val albumId: String,
    val albumTitle: String,
    val chapterTitle: String,
    val downloadedPages: Int,
    val totalPages: Int,
    val status: DownloadStatus,
    val errorMessage: String? = null,
)
