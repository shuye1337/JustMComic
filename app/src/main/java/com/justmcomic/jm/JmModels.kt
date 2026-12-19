package com.justmcomic.jm

import kotlinx.serialization.json.JsonObject

/**
 * Single chapter entry inside [JmAlbumDetail.episodeList].
 */
data class JmEpisode(
    val photoId: String,
    val sort: Int,
    val title: String,
)

/**
 * Related comic recommendation inside [JmAlbumDetail.relatedList].
 */
data class JmRelatedAlbum(
    val id: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    val image: String = "",
)

/**
 * Full comic album metadata.
 */
data class JmAlbumDetail(
    val albumId: String,
    val scrambleId: String,
    val name: String,
    val episodeList: List<JmEpisode>,
    val pageCount: Int,
    val pubDate: String,
    val updateDate: String,
    val likes: String,
    val views: String,
    val commentCount: Int,
    val works: List<String>,
    val actors: List<String>,
    val authors: List<String>,
    val tags: List<String>,
    val relatedList: List<JmRelatedAlbum> = emptyList(),
    val description: String = "",
    val isFavorite: Boolean = false,
    val liked: Boolean = false,
    val seriesId: String = "0",
) {
    val id: String get() = albumId
    val title: String get() = name
    val author: String get() = authors.firstOrNull() ?: JmConstants.DEFAULT_AUTHOR
    val oname: String get() = JmTextParser.parseOrigAlbumName(name) ?: name
    val authorOname: String get() = "【$author】$oname"
    val idOname: String get() = "[$id] $oname"

    /**
     * Builds a skeleton [JmPhotoDetail] for the chapter at [index].
     * Call [JmClient.checkPhoto] or [JmClient.getPhotoDetail] to populate [JmPhotoDetail.pageArr]
     * and [JmPhotoDetail.dataOriginalDomain].
     */
    fun getPhotoStub(index: Int): JmPhotoDetail {
        val ep = episodeList[index]
        return JmPhotoDetail(
            photoId = ep.photoId,
            name = ep.title,
            seriesId = albumId,
            sort = ep.sort,
            scrambleId = scrambleId,
            fromAlbum = this,
        )
    }
}

/**
 * Chapter / photo detail containing image filenames and scramble metadata.
 */
data class JmPhotoDetail(
    val photoId: String,
    val name: String,
    val seriesId: String,
    val sort: Int,
    val rawTags: String = "",
    val scrambleId: String = "",
    val pageArr: List<String> = emptyList(),
    val dataOriginalDomain: String? = null,
    val dataOriginal0: String? = null,
    val queryParams: String? = null,
    val rawAuthor: String? = null,
    val fromAlbum: JmAlbumDetail? = null,
) {
    val id: String get() = photoId
    val title: String get() = name
    val isSingleAlbum: Boolean get() = seriesId == "0" || seriesId.isEmpty()
    val albumId: String get() = if (isSingleAlbum) photoId else seriesId

    val albumIndex: Int
        get() = if (isSingleAlbum && sort == 2) 1 else sort

    val indexTitle: String get() = "第${albumIndex}話 $name"

    val author: String
        get() = fromAlbum?.author
            ?: rawAuthor?.trim()?.takeIf { it.isNotEmpty() }
            ?: JmConstants.DEFAULT_AUTHOR

    val tags: List<String>
        get() {
            if (fromAlbum != null) return fromAlbum.tags
            if (rawTags.isBlank()) return emptyList()
            return if (',' in rawTags) {
                rawTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            } else {
                rawTags.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            }
        }

    val oname: String get() = JmTextParser.parseOrigAlbumName(name) ?: name

    val imageCount: Int get() = pageArr.size

    fun getImageUrl(imgName: String): String {
        val domain = dataOriginalDomain
            ?: throw JmException("图片域名为空 (photoId=$photoId)")
        return "${JmConstants.PROTOCOL_HTTPS}$domain/media/photos/$photoId/$imgName"
    }

    fun getImageDetail(index: Int): JmImageDetail {
        if (index !in pageArr.indices) {
            throw IndexOutOfBoundsException("image index out of range for photo-$photoId: $index/${pageArr.size}")
        }
        val effectiveScrambleId = scrambleId.ifEmpty { JmConstants.SCRAMBLE_220980.toString() }
        return JmImageDetail.of(
            photoId = photoId,
            scrambleId = effectiveScrambleId,
            imageUrl = getImageUrl(pageArr[index]),
            queryParams = queryParams,
            index = index + 1,
        )
    }

    fun createImageDetails(): List<JmImageDetail> =
        pageArr.indices.map { getImageDetail(it) }
}

/**
 * Single page image descriptor.
 */
data class JmImageDetail(
    val photoId: String,
    val scrambleId: String,
    val imageUrl: String,
    val fileName: String,
    val fileSuffix: String,
    val queryParams: String? = null,
    val index: Int = -1,
) {
    val filenameWithoutSuffix: String get() = fileName
    val filename: String get() = fileName + fileSuffix
    val isGif: Boolean get() = fileSuffix.equals(".gif", ignoreCase = true)

    val downloadUrl: String
        get() = if (queryParams.isNullOrEmpty()) imageUrl else "$imageUrl?$queryParams"

    companion object {
        fun of(
            photoId: String,
            scrambleId: String,
            imageUrl: String,
            queryParams: String? = null,
            index: Int = -1,
        ): JmImageDetail {
            require(scrambleId.isNotBlank()) { "图片的 scrambleId 不能为空" }
            val slashIdx = imageUrl.lastIndexOf('/')
            val dotIdx = imageUrl.lastIndexOf('.')
            val name = if (slashIdx >= 0 && dotIdx > slashIdx) {
                imageUrl.substring(slashIdx + 1, dotIdx)
            } else {
                imageUrl.substringAfterLast('/')
            }
            val suffix = if (dotIdx > slashIdx) imageUrl.substring(dotIdx) else ""
            return JmImageDetail(
                photoId = photoId,
                scrambleId = scrambleId,
                imageUrl = imageUrl,
                fileName = name,
                fileSuffix = suffix,
                queryParams = queryParams,
                index = index,
            )
        }
    }
}

/**
 * Category pair returned in search/favorite list items.
 */
data class JmCategoryRef(
    val id: String,
    val title: String,
)

/**
 * Lightweight comic item inside search, category, and favorite pages.
 */
data class JmAlbumSummary(
    val id: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    val image: String = "",
    val category: JmCategoryRef? = null,
    val categorySub: JmCategoryRef? = null,
    val tags: List<String> = emptyList(),
    val latestEp: String? = null,
    val latestEpAid: String? = null,
    val updateAt: Long? = null,
    val likes: String? = null,
    val liked: Boolean = false,
    val isFavorite: Boolean = false,
    val hasUpdateBadge: Boolean = false,
)

/**
 * Search / category listing page.
 */
data class JmSearchPage(
    val items: List<JmAlbumSummary>,
    val total: Int,
    val pageNumber: Int? = null,
    val singleAlbum: JmAlbumDetail? = null,
) {
    val pageSize: Int get() = JmConstants.PAGE_SIZE_SEARCH
    val pageCount: Int get() = if (total <= 0) 0 else (total + pageSize - 1) / pageSize
    val isSingleAlbum: Boolean get() = singleAlbum != null

    companion object {
        fun wrapSingleAlbum(album: JmAlbumDetail, pageNumber: Int? = null): JmSearchPage =
            JmSearchPage(
                items = listOf(
                    JmAlbumSummary(
                        id = album.albumId,
                        name = album.name,
                        author = album.author,
                        description = album.description,
                        tags = album.tags,
                    )
                ),
                total = 1,
                pageNumber = pageNumber,
                singleAlbum = album,
            )
    }
}

typealias JmCategoryPage = JmSearchPage

/**
 * User favorite folder metadata.
 */
data class JmFavoriteFolder(
    val fid: String,
    val name: String,
    val uid: String? = null,
)

/**
 * Favorite folder listing page.
 */
data class JmFavoritePage(
    val items: List<JmAlbumSummary>,
    val folders: List<JmFavoriteFolder>,
    val total: Int,
    val pageNumber: Int? = null,
) {
    val pageSize: Int get() = JmConstants.PAGE_SIZE_FAVORITE
    val pageCount: Int get() = if (total <= 0) 0 else (total + pageSize - 1) / pageSize
}

/**
 * Comment entity (supports nested replies).
 */
data class JmComment(
    val commentId: String,
    val albumId: String? = null,
    val userId: String? = null,
    val parentCommentId: String? = null,
    val content: String,
    val username: String? = null,
    val nickname: String? = null,
    val isSpoiler: Boolean = false,
    val createdAt: String? = null,
    val likes: Int? = null,
    val replies: List<JmComment> = emptyList(),
) {
    val displayAuthor: String get() = nickname?.takeIf { it.isNotBlank() } ?: username.orEmpty()
}

/**
 * Paginated comment list.
 */
data class JmCommentPage(
    val comments: List<JmComment>,
    val total: Int? = null,
    val pageNumber: Int? = null,
    val rawHtml: String? = null,
) {
    val pageSize: Int get() = JmConstants.PAGE_SIZE_COMMENT
    val pageCount: Int?
        get() = total?.let { (it + pageSize - 1) / pageSize }

    /** Total comments on this page including nested replies recursively. */
    val totalCommentCount: Int
        get() {
            fun count(c: JmComment): Int = 1 + c.replies.sumOf(::count)
            return comments.sumOf(::count)
        }
}

/**
 * Login result returned by [JmClient.login].
 */
data class JmLoginResult(
    val username: String,
    val uid: String? = null,
    val email: String? = null,
    val emailVerified: String? = null,
    val photo: String? = null,
    val fname: String? = null,
    val gender: String? = null,
    val message: String? = null,
    val coin: Int? = null,
    val albumFavorites: Int? = null,
    val albumFavoritesMax: Int? = null,
    val avs: String? = null,
    val jwtToken: String? = null,
    val levelName: String? = null,
    val level: Int? = null,
    val nextLevelExp: Int? = null,
    val exp: String? = null,
    val expPercent: Int? = null,
    val cookies: Map<String, String> = emptyMap(),
)

/**
 * Result of submitting or replying to a comment.
 */
data class JmCommentSubmitResult(
    val cid: String? = null,
    val message: String = "",
)

/**
 * Result of toggling favorite status via mobile API.
 */
data class JmFavoriteToggleResult(
    val status: String,
    val type: String,
    val message: String,
)

/**
 * Single day entry in the mobile API daily checkin matrix.
 */
data class JmDailyRecordDay(
    val date: String,
    val signed: Boolean?,
    val bonus: Boolean,
)

/**
 * Daily check-in event & calendar info (supports both API and HTML payloads).
 */
data class JmDailyInfo(
    val dailyId: String? = null,
    val eventName: String? = null,
    val currentProgress: String? = null,
    val threeDaysCoin: String? = null,
    val threeDaysExp: String? = null,
    val sevenDaysCoin: String? = null,
    val sevenDaysExp: String? = null,
    val backgroundPc: String? = null,
    val backgroundPhone: String? = null,
    val records: List<List<JmDailyRecordDay>> = emptyList(),
    // HTML client fields:
    val dateArray: List<Int> = emptyList(),
    val dateMiss: List<Int> = emptyList(),
    val dateEvent: List<String> = emptyList(),
    val oldStep: Int? = null,
    val isFinishedToday: Boolean = false,
)

enum class JmCheckinStatus {
    SUCCESS,
    ALREADY_CHECKED_IN,
}

/**
 * Result of executing daily check-in.
 */
data class JmDailyCheckinResult(
    val status: JmCheckinStatus,
    val message: String,
) {
    val isSuccess: Boolean get() = status == JmCheckinStatus.SUCCESS
    val isAlreadyCheckedIn: Boolean get() = status == JmCheckinStatus.ALREADY_CHECKED_IN
}

/**
 * Result of the mobile `/setting` endpoint.
 */
data class JmSettingResult(
    val imgHost: String?,
    val jm3Version: String?,
    val rawJson: JsonObject,
)

/**
 * Single recommendation/category/serialization block on the home page.
 */
data class JmPromoteSection(
    val id: String,
    val title: String,
    val type: String,
    val slug: String? = null,
    val moreHref: String? = null,
    val items: List<JmAlbumSummary> = emptyList(),
)

/**
 * Home page data returned by [JmClient.getHomePromote].
 */
data class JmHomePage(
    val sections: List<JmPromoteSection>,
    val hotTags: List<String> = emptyList(),
)

/**
 * Paginated list returned by `/promote_list`, `/latest`, and `/serialization`.
 */
data class JmPromoteListPage(
    val items: List<JmAlbumSummary>,
    val total: Int,
    val pageNumber: Int,
    val pageSize: Int = JmConstants.PAGE_SIZE_PROMOTE_LIST,
) {
    val pageCount: Int get() = if (total <= 0) 0 else (total + pageSize - 1) / pageSize
}

/**
 * Result of liking an album (`POST /like` or `POST /ajax/vote_album`).
 */
data class JmLikeResult(
    val success: Boolean,
    val message: String,
    val status: String = "",
    val likes: String? = null,
)

/**
 * Single weekly issue metadata from `/week`.
 */
data class JmWeekCategory(
    val id: String,
    val title: String,
    val time: String = "",
)

/**
 * Weekly category tab option from `/week` (e.g. `manga`, `another`).
 */
data class JmWeekTypeOption(
    val id: String,
    val title: String,
)

/**
 * Metadata returned by [JmClient.getWeek].
 */
data class JmWeekInfo(
    val categories: List<JmWeekCategory>,
    val types: List<JmWeekTypeOption>,
)

/**
 * Weekly recommendation listing page from [JmClient.weekFilter].
 */
data class JmWeekPage(
    val items: List<JmAlbumSummary>,
    val total: Int,
    val pageNumber: Int? = null,
) {
    val pageSize: Int get() = maxOf(JmConstants.PAGE_SIZE_WEEK, items.size)
    val pageCount: Int get() = if (total <= 0) 0 else (total + pageSize - 1) / pageSize
}

/**
 * Paginated album tracking list returned by [JmClient.albumTracking].
 */
data class JmTrackingPage(
    val items: List<JmAlbumSummary>,
    val total: Int,
    val pageNumber: Int? = null,
    val hasNextPage: Boolean? = null,
) {
    val pageSize: Int get() = maxOf(JmConstants.PAGE_SIZE_TRACKING, items.size)
    val pageCount: Int
        get() = when {
            hasNextPage != null -> {
                val p = pageNumber ?: 1
                if (items.isEmpty() && !hasNextPage && p == 1) 0 else p + if (hasNextPage) 1 else 0
            }
            total <= 0 -> 0
            else -> (total + pageSize - 1) / pageSize
        }
}

/**
 * User profile summary returned by [JmClient.getUserProfile].
 */
data class JmUserProfile(
    val userId: String = "",
    val username: String = "",
    val avatar: String = "",
    val level: String = "",
    val exp: String = "",
    val fields: Map<String, String> = emptyMap(),
)

/**
 * Single chapter entry inside [JmNovelDetail.chapters].
 */
data class JmNovelChapter(
    val id: String,
    val ncid: String,
    val title: String,
    val sort: Int,
    val needBuy: Boolean = false,
    val isBuyOk: Boolean = false,
    val isNew: Boolean = false,
)

/**
 * Full light-novel metadata from `/novel?nid=...`.
 */
data class JmNovelDetail(
    val novelId: String,
    val title: String,
    val author: String = "",
    val coverPath: String = "",
    val description: String = "",
    val serialStatus: String = "",
    val views: Long = 0L,
    val likes: Long = 0L,
    val addTime: String = "",
    val updateTime: String = "",
    val tags: List<String> = emptyList(),
    val chapters: List<JmNovelChapter> = emptyList(),
    val relatedList: List<JmRelatedAlbum> = emptyList(),
) {
    val isOngoing: Boolean
        get() = serialStatus.equals("Ongoing", ignoreCase = true)
}

/**
 * Novel chapter content from `/novelchapters?ncid=...&lang=...`.
 */
data class JmNovelChapterContent(
    val ncid: String,
    val title: String,
    val rawContent: String,
    val paragraphs: List<String>,
)

/**
 * Light-novel listing or search result page from `/novels` or `/search_novels`.
 */
data class JmNovelPage(
    val items: List<JmAlbumSummary>,
    val total: Int,
    val pageNumber: Int? = 1,
)
