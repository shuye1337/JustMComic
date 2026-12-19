package com.justmcomic.jm

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Unified async interface for interacting with JMComic (mobile API or web HTML).
 */
interface JmClient {
    val config: JmClientConfig

    // ==================== Domain / Cookie / Cache Management ====================

    fun getDomainList(): List<String>
    fun setDomainList(domains: List<String>)
    fun getImageDomainList(): List<String>
    fun setImageDomainList(domains: List<String>)
    fun getDomainLatencies(): Map<String, Long> = emptyMap()
    fun getImageDomainLatencies(): Map<String, Long> = emptyMap()
    fun resetNetworkPenalties() {}
    fun exportRouteSnapshot(): DomainRouteSnapshot? = null
    fun importRouteSnapshot(snapshot: DomainRouteSnapshot, overwriteDomains: Boolean = true) {}
    suspend fun selectBestRoutes(): List<RouteLatency> = emptyList()
    fun getCookies(): Map<String, String>
    fun setCookies(cookies: Map<String, String>)
    fun getJwtToken(): String? = null
    fun setJwtToken(token: String?) {}
    fun clearCache()

    // ==================== Comic Details & Media ====================

    suspend fun getAlbumDetail(
        albumId: String,
        allowRedirect: Boolean = true,
        forceRefresh: Boolean = false,
    ): JmAlbumDetail

    suspend fun getPhotoDetail(
        photoId: String,
        fetchAlbum: Boolean = true,
        fetchScrambleId: Boolean = true,
        forceRefresh: Boolean = false,
    ): JmPhotoDetail

    /**
     * Populates missing `fromAlbum`, `pageArr`, or `dataOriginalDomain` on a skeleton [JmPhotoDetail].
     */
    suspend fun checkPhoto(photo: JmPhotoDetail): JmPhotoDetail {
        val album = photo.fromAlbum ?: getAlbumDetail(photo.albumId)
        if (photo.pageArr.isNotEmpty() && photo.dataOriginalDomain != null) {
            return if (photo.fromAlbum === album) photo else photo.copy(fromAlbum = album)
        }
        val full = getPhotoDetail(photo.photoId, fetchAlbum = false, fetchScrambleId = photo.scrambleId.isBlank())
        return full.copy(
            fromAlbum = album,
            scrambleId = full.scrambleId.ifBlank { photo.scrambleId },
        )
    }

    suspend fun fetchImageBytes(imageUrl: String): ByteArray

    suspend fun fetchDecodedImage(
        imageUrl: String,
        scrambleId: Int? = null,
        decode: Boolean = true,
    ): Bitmap

    suspend fun fetchDecodedImage(
        image: JmImageDetail,
        decode: Boolean = true,
    ): Bitmap = fetchDecodedImage(
        imageUrl = image.downloadUrl,
        scrambleId = image.scrambleId.toIntOrNull(),
        decode = decode,
    )

    suspend fun fetchDecodedImageBytes(
        imageUrl: String,
        scrambleId: Int? = null,
        decode: Boolean = true,
        @Suppress("DEPRECATION")
        outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        quality: Int = 95,
    ): ByteArray

    suspend fun fetchDecodedImageBytes(
        image: JmImageDetail,
        decode: Boolean = true,
        @Suppress("DEPRECATION")
        outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        quality: Int = 95,
    ): ByteArray = fetchDecodedImageBytes(
        imageUrl = image.downloadUrl,
        scrambleId = image.scrambleId.toIntOrNull(),
        decode = decode,
        outputFormat = outputFormat,
        quality = quality,
    )

    suspend fun getAlbumCoverUrl(albumId: String, size: String = ""): String {
        val domain = getImageDomainList().firstOrNull() ?: JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.first()
        return JmTextParser.getAlbumCoverUrl(albumId, domain, size)
    }

    suspend fun fetchAlbumCoverBytes(albumId: String, size: String = ""): ByteArray =
        fetchImageBytes(getAlbumCoverUrl(albumId, size))

    // ==================== Home Promote / Latest / Serialization / Like ====================

    suspend fun getHomePromote(forceRefresh: Boolean = false): JmHomePage

    suspend fun getPromoteList(
        promoteId: String,
        page: Int = 0,
        forceRefresh: Boolean = false,
    ): JmPromoteListPage

    suspend fun getLatestComics(
        page: Int = 0,
        forceRefresh: Boolean = false,
    ): JmPromoteListPage

    suspend fun getSerialization(
        type: JmSerializationType = JmSerializationType.ALL,
        date: Int = 1,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): JmPromoteListPage

    suspend fun getHotTags(forceRefresh: Boolean = false): List<String>

    suspend fun likeAlbum(albumId: String): JmLikeResult

    // ==================== Search & Categories / Rankings ====================

    suspend fun search(
        searchQuery: String,
        page: Int = 1,
        target: JmSearchTarget = JmSearchTarget.SITE,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
        forceRefresh: Boolean = false,
    ): JmSearchPage

    suspend fun searchSite(
        searchQuery: String,
        page: Int = 1,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): JmSearchPage = search(searchQuery, page, JmSearchTarget.SITE, orderBy, time, category, subCategory, year, month)

    suspend fun searchWork(
        searchQuery: String,
        page: Int = 1,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): JmSearchPage = search(searchQuery, page, JmSearchTarget.WORK, orderBy, time, category, subCategory, year, month)

    suspend fun searchAuthor(
        searchQuery: String,
        page: Int = 1,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): JmSearchPage = search(searchQuery, page, JmSearchTarget.AUTHOR, orderBy, time, category, subCategory, year, month)

    suspend fun searchTag(
        searchQuery: String,
        page: Int = 1,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): JmSearchPage = search(searchQuery, page, JmSearchTarget.TAG, orderBy, time, category, subCategory, year, month)

    suspend fun searchActor(
        searchQuery: String,
        page: Int = 1,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): JmSearchPage = search(searchQuery, page, JmSearchTarget.ACTOR, orderBy, time, category, subCategory, year, month)

    suspend fun categoriesFilter(
        page: Int = 1,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        subCategory: String? = null,
        forceRefresh: Boolean = false,
    ): JmCategoryPage

    suspend fun dayRanking(
        page: Int = 1,
        category: JmCategory = JmCategory.ALL,
        forceRefresh: Boolean = false,
    ): JmCategoryPage =
        categoriesFilter(page, JmTimeRange.TODAY, category, JmOrderBy.VIEW, forceRefresh = forceRefresh)

    suspend fun weekRanking(
        page: Int = 1,
        category: JmCategory = JmCategory.ALL,
        forceRefresh: Boolean = false,
    ): JmCategoryPage =
        categoriesFilter(page, JmTimeRange.WEEK, category, JmOrderBy.VIEW, forceRefresh = forceRefresh)

    suspend fun monthRanking(
        page: Int = 1,
        category: JmCategory = JmCategory.ALL,
        forceRefresh: Boolean = false,
    ): JmCategoryPage =
        categoriesFilter(page, JmTimeRange.MONTH, category, JmOrderBy.VIEW, forceRefresh = forceRefresh)

    // ==================== Weekly Must-See / Tracking / Profile / Tags / Novels ====================

    suspend fun getWeek(forceRefresh: Boolean = false): JmWeekInfo

    suspend fun weekFilter(
        categoryId: String? = null,
        weekType: String = JmWeekType.MANGA.value,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): JmWeekPage

    suspend fun albumTracking(
        page: Int = 1,
        username: String = "",
    ): JmTrackingPage

    suspend fun isAlbumTracked(albumId: String): Boolean

    suspend fun toggleAlbumTracking(albumId: String): Boolean

    suspend fun getUserProfile(
        userId: String? = null,
        username: String = "",
    ): JmUserProfile

    suspend fun deleteComment(
        commentId: String,
        albumId: String? = null,
    ): Boolean

    suspend fun getFavoriteTags(): List<String>

    suspend fun updateFavoriteTags(
        tags: List<String>,
        remove: Boolean = false,
    ): Boolean

    suspend fun getNovelDetail(novelId: String): JmNovelDetail

    suspend fun getNovelChapter(
        ncid: String,
        lang: String? = null,
    ): JmNovelChapterContent

    suspend fun getNovels(
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        forceRefresh: Boolean = false,
    ): JmNovelPage

    suspend fun searchNovels(
        searchQuery: String,
        forceRefresh: Boolean = false,
    ): JmNovelPage

    // ==================== Account / Favorites / Comments / Daily ====================

    suspend fun login(username: String, password: String): JmLoginResult

    suspend fun favoriteFolder(
        page: Int = 1,
        orderBy: JmFavoriteOrderBy = JmFavoriteOrderBy.FAVORITE_TIME,
        folderId: String = "0",
        username: String = "",
    ): JmFavoritePage

    suspend fun addFavoriteAlbum(
        albumId: String,
        folderId: String = "0",
        rollbackWhenMismatch: Boolean = true,
    )

    suspend fun deleteFavoriteAlbum(
        albumId: String,
        folderId: String = "0",
        rollbackWhenMismatch: Boolean = true,
    )

    suspend fun createFavoriteFolder(folderName: String, username: String = "")
    suspend fun renameFavoriteFolder(folderId: String, folderName: String, username: String = "")
    suspend fun deleteFavoriteFolder(folderId: String, username: String = "")
    suspend fun moveFavoriteAlbum(albumId: String, folderId: String, username: String = "")

    suspend fun albumComments(
        jmId: String,
        page: Int = 1,
        series: Int = 1,
        withAdWcm: Int = 1,
        needTotal: Boolean = true,
    ): JmCommentPage

    suspend fun forumComments(
        page: Int = 1,
        withAdWcm: Int = 1,
    ): JmCommentPage

    suspend fun postComment(
        albumOrPhotoId: String,
        comment: String,
        commentId: String? = null,
        isSpoiler: Boolean = false,
        originator: String = "",
    ): JmCommentSubmitResult

    suspend fun getDaily(
        userId: String? = null,
        dailyId: String? = null,
    ): JmDailyInfo

    suspend fun dailyCheckin(
        dailyId: String? = null,
        userId: String? = null,
        oldStep: Int = 1,
        date: String? = null,
    ): JmDailyCheckinResult

    // ==================== Pagination Flows ====================

    fun searchFlow(
        searchQuery: String,
        startPage: Int = 1,
        target: JmSearchTarget = JmSearchTarget.SITE,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        subCategory: String? = null,
        year: Int? = null,
        month: Int? = null,
    ): Flow<JmSearchPage> = flow {
        var page = startPage
        while (true) {
            val result = search(searchQuery, page, target, orderBy, time, category, subCategory, year, month)
            emit(result)
            if (page >= result.pageCount || result.items.isEmpty()) break
            page++
        }
    }

    fun weekFilterFlow(
        categoryId: String? = null,
        weekType: String = JmWeekType.MANGA.value,
        startPage: Int = 1,
    ): Flow<JmWeekPage> = flow {
        var page = startPage
        while (true) {
            val result = weekFilter(categoryId, weekType, page)
            emit(result)
            if (page >= result.pageCount || result.items.isEmpty()) break
            page++
        }
    }

    fun albumTrackingFlow(
        startPage: Int = 1,
        username: String = "",
    ): Flow<JmTrackingPage> = flow {
        var page = startPage
        while (true) {
            val result = albumTracking(page, username)
            emit(result)
            if (page >= result.pageCount || result.items.isEmpty()) break
            page++
        }
    }

    fun categoriesFilterFlow(
        startPage: Int = 1,
        time: JmTimeRange = JmTimeRange.ALL,
        category: JmCategory = JmCategory.ALL,
        orderBy: JmOrderBy = JmOrderBy.LATEST,
        subCategory: String? = null,
    ): Flow<JmCategoryPage> = flow {
        var page = startPage
        while (true) {
            val result = categoriesFilter(page, time, category, orderBy, subCategory)
            emit(result)
            if (page >= result.pageCount || result.items.isEmpty()) break
            page++
        }
    }

    fun favoriteFolderFlow(
        startPage: Int = 1,
        orderBy: JmFavoriteOrderBy = JmFavoriteOrderBy.FAVORITE_TIME,
        folderId: String = "0",
        username: String = "",
    ): Flow<JmFavoritePage> = flow {
        var page = startPage
        while (true) {
            val result = favoriteFolder(page, orderBy, folderId, username)
            emit(result)
            if (page >= result.pageCount || result.items.isEmpty()) break
            page++
        }
    }

    fun albumCommentsFlow(
        jmId: String,
        startPage: Int = 1,
        series: Int = 1,
        withAdWcm: Int = 1,
        needTotal: Boolean = true,
    ): Flow<JmCommentPage> = flow {
        var page = startPage
        var cachedTotal: Int? = null
        while (true) {
            val result = albumComments(
                jmId = jmId,
                page = page,
                series = series,
                withAdWcm = withAdWcm,
                needTotal = needTotal && page == startPage,
            )
            val resolved = if (page == startPage) {
                cachedTotal = result.total
                result
            } else if (result.total == null && cachedTotal != null) {
                result.copy(total = cachedTotal)
            } else {
                result
            }
            emit(resolved)

            val pageCount = resolved.pageCount
            if (pageCount != null) {
                if (page >= pageCount) break
            } else if (resolved.rawHtml != null) {
                if (!JmTextParser.hasHtmlCommentNextPage(resolved.rawHtml, page)) break
            } else if (resolved.comments.isEmpty()) {
                break
            }
            page++
        }
    }

    fun forumCommentsFlow(
        startPage: Int = 1,
        withAdWcm: Int = 1,
    ): Flow<JmCommentPage> = flow {
        var page = startPage
        var previousIds: List<String>? = null
        while (true) {
            val result = forumComments(page = page, withAdWcm = withAdWcm)
            val ids = result.comments.map { it.commentId }
            if (ids.isEmpty()) break
            if (result.pageCount == null && ids == previousIds) break
            emit(result)
            val pageCount = result.pageCount
            if (pageCount != null && page >= pageCount) break
            previousIds = ids
            page++
        }
    }

    fun promoteListFlow(promoteId: String, startPage: Int = 0): Flow<JmPromoteListPage> = flow {
        var page = startPage
        while (true) {
            val result = getPromoteList(promoteId = promoteId, page = page)
            emit(result)
            if (result.items.isEmpty() || page + 1 >= result.pageCount) break
            page++
        }
    }

    fun latestComicsFlow(startPage: Int = 0): Flow<JmPromoteListPage> = flow {
        var page = startPage
        while (true) {
            val result = getLatestComics(page = page)
            emit(result)
            if (result.items.isEmpty() || page + 1 >= result.pageCount) break
            page++
        }
    }

    fun serializationFlow(
        type: JmSerializationType = JmSerializationType.ALL,
        date: Int = 1,
        startPage: Int = 1,
    ): Flow<JmPromoteListPage> = flow {
        var page = startPage
        while (true) {
            val result = getSerialization(type = type, date = date, page = page)
            emit(result)
            if (result.items.isEmpty() || page >= result.pageCount) break
            page++
        }
    }
}

/**
 * Measured health & latency snapshot for a candidate domain route.
 */
data class RouteLatency(
    val domain: String,
    val latencyMs: Long?,
    val failCount: Int,
)

/**
 * Shared client infrastructure: domain health-based failover, retry loop, image fetching, and optional cache.
 */
abstract class AbstractJmClient(
    override val config: JmClientConfig,
    protected val transport: JmHttpTransport,
    initialDomains: List<String>,
    protected val isApiClient: Boolean,
    private val reauthProvider: (suspend () -> Boolean)? = null,
) : JmClient {

    protected val domainRouter = DomainRouter(
        initialDomains = initialDomains,
        initialImageDomains = config.customImageDomains.ifEmpty { JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.shuffled() },
        imageTopK = config.imageTopK,
    )

    @Volatile
    protected var cookiesMap: Map<String, String> = config.initialCookies.toMap()

    @Volatile
    protected var currentUsername: String? = config.initialUsername?.takeIf { it.isNotBlank() }

    @Volatile
    protected var currentUserId: String? = config.initialUserId?.takeIf { it.isNotBlank() }

    private val cache = JmResponseCache(maxEntries = config.cacheMaxEntries)

    override fun getDomainList(): List<String> = domainRouter.getDomains()

    override fun setDomainList(domains: List<String>) {
        domainRouter.setDomains(domains)
    }

    override fun getImageDomainList(): List<String> = domainRouter.getImageDomains()

    override fun getDomainLatencies(): Map<String, Long> = domainRouter.getLatencies(isImage = false)

    override fun getImageDomainLatencies(): Map<String, Long> = domainRouter.getLatencies(isImage = true)

    protected fun getDomainFailCounts(isImage: Boolean): Map<String, Int> =
        domainRouter.getFailCounts(isImage = isImage)

    protected fun recordDomainResult(domain: String, latencyMs: Long?, isImage: Boolean, success: Boolean) {
        domainRouter.recordResult(domain, latencyMs, isImage = isImage, success = success)
    }

    protected fun reorderDomainsByHealth(isImage: Boolean) {
        domainRouter.reorderByHealth(isImage = isImage)
    }

    override fun resetNetworkPenalties() {
        domainRouter.resetPenalties()
    }

    override fun exportRouteSnapshot(): DomainRouteSnapshot = domainRouter.exportSnapshot()

    override fun importRouteSnapshot(snapshot: DomainRouteSnapshot, overwriteDomains: Boolean) {
        domainRouter.importSnapshot(snapshot, overwriteDomains = overwriteDomains)
    }

    override fun setImageDomainList(domains: List<String>) {
        domainRouter.setImageDomains(domains)
    }

    protected fun registerImageDomainFirst(imgHost: String?): String? =
        domainRouter.registerImageDomainFirst(imgHost)

    override fun getCookies(): Map<String, String> = cookiesMap

    override fun setCookies(cookies: Map<String, String>) {
        cookiesMap = cookies.toMap()
    }

    override fun clearCache() {
        cache.clear()
    }

    /**
     * Executes [block] and, on [JmAuthExpiredException], asks [reauthProvider] to refresh
     * session credentials once before retrying [block] a single time.
     */
    protected suspend fun <T> withSingleReauth(block: suspend () -> T): T {
        return try {
            block()
        } catch (authError: JmAuthExpiredException) {
            val refreshed = reauthProvider?.invoke() == true
            if (!refreshed) throw authError
            block()
        }
    }

    protected suspend fun <T : Any> cached(
        key: String,
        tier: JmCacheTier = JmCacheTier.DETAIL,
        forceRefresh: Boolean = false,
        loader: suspend () -> T,
    ): T {
        if (!config.enableCache) return loader()
        return cache.getOrLoad(key = key, tier = tier, forceRefresh = forceRefresh, loader = loader)
    }

    protected open suspend fun ensureInitialized() {}

    protected open fun prepareHeadersForRequest(
        baseHeaders: Map<String, String>,
        domain: String?,
        isImage: Boolean,
    ): Map<String, String> = baseHeaders

    protected open fun validateResponseForRetry(
        response: JmHttpResponse,
        isImage: Boolean,
        ts: String?,
    ) {
        if (isImage) {
            requireImageSuccess(response)
        }
    }

    protected fun requireImageSuccess(response: JmHttpResponse) {
        val contentType = response.header("Content-Type")?.trim()?.lowercase().orEmpty()
        val isNonImagePayload = contentType.startsWith("text/html") ||
            contentType.startsWith("text/plain") ||
            contentType.startsWith("application/json")
        if (response.statusCode != 200 || response.bodyBytes.isEmpty() || isNonImagePayload) {
            val details = buildString {
                append("禁漫图片获取失败: [${response.url}]")
                if (response.statusCode != 200) append("，http状态码=${response.statusCode}")
                if (response.bodyBytes.isEmpty()) append("，响应数据为空")
                if (isNonImagePayload) append("，响应类型异常=$contentType")
            }
            throw JmResponseException(
                message = details,
                httpCode = response.statusCode,
                url = response.url,
            )
        }
    }

    protected suspend fun executeWithRetry(
        urlOrPath: String,
        method: JmHttpRequest.Method = JmHttpRequest.Method.GET,
        headers: Map<String, String> = emptyMap(),
        queryParams: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        cookiesOverride: Map<String, String>? = null,
        followRedirects: Boolean = true,
        isImage: Boolean = false,
        ts: String? = null,
        retryTimesOverride: Int? = null,
        timeoutProfile: JmTimeoutProfile = if (isImage) JmTimeoutProfile.IMAGE else JmTimeoutProfile.API,
    ): JmHttpResponse = executeWithRetryDecoded(
        urlOrPath = urlOrPath,
        method = method,
        headers = headers,
        queryParams = queryParams,
        formBody = formBody,
        cookiesOverride = cookiesOverride,
        followRedirects = followRedirects,
        isImage = isImage,
        ts = ts,
        retryTimesOverride = retryTimesOverride,
        timeoutProfile = timeoutProfile,
        decoder = { resp ->
            validateResponseForRetry(resp, isImage, ts)
            Unit
        },
    ).first

    private sealed interface AttemptOutcome<out T> {
        data class Success<T>(val response: JmHttpResponse, val decoded: T) : AttemptOutcome<T>
        data class Failure(val error: RetryAttemptError) : AttemptOutcome<Nothing>
        data class Fatal(val error: Throwable) : AttemptOutcome<Nothing>
    }

    protected suspend fun <T> executeWithRetryDecoded(
        urlOrPath: String,
        method: JmHttpRequest.Method = JmHttpRequest.Method.GET,
        headers: Map<String, String> = emptyMap(),
        queryParams: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        cookiesOverride: Map<String, String>? = null,
        followRedirects: Boolean = true,
        isImage: Boolean = false,
        ts: String? = null,
        retryTimesOverride: Int? = null,
        timeoutProfile: JmTimeoutProfile = if (isImage) JmTimeoutProfile.IMAGE else JmTimeoutProfile.API,
        decoder: (JmHttpResponse) -> T,
    ): Pair<JmHttpResponse, T> {
        val maxRetry = retryTimesOverride ?: config.retryTimes
        require(maxRetry >= 0) { "retryTimes must be >= 0, got $maxRetry" }

        val isPath = urlOrPath.startsWith("/")
        val candidates: List<String>?
        val reqPath: String?
        val isImageTarget: Boolean

        if (isPath) {
            val currentDomains = getDomainList()
            if (currentDomains.isEmpty()) {
                throw JmRetryExhaustedException("无可用域名列表: [$urlOrPath]", emptyList())
            }
            reqPath = urlOrPath
            candidates = currentDomains
            isImageTarget = false
        } else if (isImage) {
            val mediaInfo = JmTextParser.parseJmMediaUrl(
                url = urlOrPath,
                imageDomains = getImageDomainList(),
                preferOriginal = !isApiClient,
            )
            if (mediaInfo != null) {
                reqPath = mediaInfo.mediaPath
                candidates = mediaInfo.candidateDomains
                isImageTarget = true
            } else {
                reqPath = null
                candidates = null
                isImageTarget = false
            }
        } else {
            reqPath = null
            candidates = null
            isImageTarget = false
        }

        val effectiveCookies = cookiesOverride ?: cookiesMap
        val allowHedging = config.dispatchMode == JmDispatchMode.BALANCED_HEDGED &&
            method == JmHttpRequest.Method.GET &&
            retryTimesOverride != 0 &&
            config.maxHedgesPerRequest > 0 &&
            candidates != null &&
            candidates.size >= 2 &&
            maxRetry >= 1

        if (allowHedging && reqPath != null) {
            return executeHedged(
                urlOrPath = urlOrPath,
                reqPath = reqPath,
                candidates = candidates,
                isImageTarget = isImageTarget,
                isImage = isImage,
                headers = headers,
                queryParams = queryParams,
                effectiveCookies = effectiveCookies,
                followRedirects = followRedirects,
                maxRetry = maxRetry,
                timeoutProfile = timeoutProfile,
                decoder = decoder,
            )
        }

        val errors = ArrayList<RetryAttemptError>()
        val triedDomains = LinkedHashSet<String>()

        for (retry in 0..maxRetry) {
            val domain = if (candidates != null) {
                domainRouter.selectDomain(
                    candidates = candidates,
                    isImage = isImageTarget,
                    exclude = triedDomains,
                )
            } else {
                null
            }
            if (domain != null) {
                triedDomains.add(domain)
            }
            val reqUrl = if (domain != null && reqPath != null) {
                JmTextParser.formatUrl(reqPath, domain)
            } else {
                urlOrPath
            }
            val reqHeaders = prepareHeadersForRequest(headers, domain, isImage)

            val startNs = System.nanoTime()
            try {
                val resp = transport.execute(
                    JmHttpRequest(
                        url = reqUrl,
                        method = method,
                        headers = reqHeaders,
                        queryParams = queryParams,
                        formBody = formBody,
                        cookies = effectiveCookies,
                        followRedirects = followRedirects,
                        timeoutProfile = timeoutProfile,
                    )
                )
                val decoded = decoder(resp)
                if (domain != null) {
                    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val latencyMetric = resp.ttfbMs ?: elapsedMs
                    recordDomainResult(domain, latencyMetric, isImageTarget, success = true)
                }
                return resp to decoded
            } catch (e: JmAuthExpiredException) {
                // Auth failures are terminal and should not burn retries across domains
                throw e
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (e !is IOException && e !is JmException) throw e

                if (domain != null) {
                    recordDomainResult(domain, latencyMs = null, isImage = isImageTarget, success = false)
                }
                errors.add(RetryAttemptError(domain = domain, url = reqUrl, retryIndex = retry, error = e))
            }
        }

        val tried = errors.mapNotNull { it.domain }.distinct().ifEmpty { getDomainList() }
        throw JmRetryExhaustedException("请求重试全部失败: [$urlOrPath], $tried", errors)
    }

    private suspend fun <T> executeHedged(
        urlOrPath: String,
        reqPath: String,
        candidates: List<String>,
        isImageTarget: Boolean,
        isImage: Boolean,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
        effectiveCookies: Map<String, String>,
        followRedirects: Boolean,
        maxRetry: Int,
        timeoutProfile: JmTimeoutProfile,
        decoder: (JmHttpResponse) -> T,
    ): Pair<JmHttpResponse, T> {
        val hedgeDelayMs = if (isImageTarget) config.hedgeImageDelayMs else config.hedgeApiDelayMs
        val maxAttempts = maxRetry + 1
        val errors = ArrayList<RetryAttemptError>()
        val triedDomains = LinkedHashSet<String>()

        return coroutineScope {
            val channel = Channel<AttemptOutcome<T>>(Channel.UNLIMITED)
            val activeJobs = ArrayList<kotlinx.coroutines.Job>()
            var attemptsStarted = 0
            var hedgesUsed = 0
            var inFlight = 0

            fun cancelAllActive() {
                for (job in activeJobs) {
                    if (job.isActive) job.cancel()
                }
                activeJobs.clear()
            }

            fun launchDomainAttempt(domain: String) {
                val retryIndex = attemptsStarted
                attemptsStarted++
                inFlight++
                triedDomains.add(domain)
                val reqUrl = JmTextParser.formatUrl(reqPath, domain)
                val reqHeaders = prepareHeadersForRequest(headers, domain, isImage)
                val job = launch {
                    val startNs = System.nanoTime()
                    try {
                        val resp = transport.execute(
                            JmHttpRequest(
                                url = reqUrl,
                                method = JmHttpRequest.Method.GET,
                                headers = reqHeaders,
                                queryParams = queryParams,
                                cookies = effectiveCookies,
                                followRedirects = followRedirects,
                                timeoutProfile = timeoutProfile,
                            )
                        )
                        val decoded = decoder(resp)
                        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        val latencyMetric = resp.ttfbMs ?: elapsedMs
                        recordDomainResult(domain, latencyMetric, isImageTarget, success = true)
                        channel.trySend(AttemptOutcome.Success(resp, decoded))
                    } catch (e: JmAuthExpiredException) {
                        channel.trySend(AttemptOutcome.Fatal(e))
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        if (e !is IOException && e !is JmException) {
                            channel.trySend(AttemptOutcome.Fatal(e))
                        } else {
                            recordDomainResult(domain, latencyMs = null, isImage = isImageTarget, success = false)
                            channel.trySend(
                                AttemptOutcome.Failure(
                                    RetryAttemptError(domain = domain, url = reqUrl, retryIndex = retryIndex, error = e)
                                )
                            )
                        }
                    }
                }
                activeJobs.add(job)
            }

            val primaryDomain = domainRouter.selectDomain(candidates, isImage = isImageTarget)
            launchDomainAttempt(primaryDomain)

            while (inFlight > 0) {
                val canHedge = hedgesUsed < config.maxHedgesPerRequest &&
                    attemptsStarted < maxAttempts &&
                    inFlight == 1 &&
                    domainRouter.selectAlternateDomain(candidates, isImageTarget, triedDomains) != null

                val outcome = if (canHedge) {
                    withTimeoutOrNull(hedgeDelayMs) { channel.receive() }
                } else {
                    channel.receive()
                }

                if (outcome == null) {
                    val alternate = domainRouter.selectAlternateDomain(candidates, isImageTarget, triedDomains)
                    if (alternate != null && attemptsStarted < maxAttempts) {
                        hedgesUsed++
                        launchDomainAttempt(alternate)
                    }
                    continue
                }

                inFlight--
                when (outcome) {
                    is AttemptOutcome.Success -> {
                        cancelAllActive()
                        return@coroutineScope outcome.response to outcome.decoded
                    }
                    is AttemptOutcome.Fatal -> {
                        cancelAllActive()
                        throw outcome.error
                    }
                    is AttemptOutcome.Failure -> {
                        errors.add(outcome.error)
                        if (inFlight == 0 && attemptsStarted < maxAttempts) {
                            val nextDomain = domainRouter.selectDomain(
                                candidates = candidates,
                                isImage = isImageTarget,
                                exclude = triedDomains,
                            )
                            launchDomainAttempt(nextDomain)
                        }
                    }
                }
            }

            val tried = errors.mapNotNull { it.domain }.distinct().ifEmpty { getDomainList() }
            throw JmRetryExhaustedException("请求重试全部失败: [$urlOrPath], $tried", errors)
        }
    }

    override suspend fun fetchImageBytes(imageUrl: String): ByteArray {
        ensureInitialized()
        val imageHeaders = if (isApiClient) {
            JmConstants.APP_HEADERS_TEMPLATE + JmConstants.APP_HEADERS_IMAGE
        } else {
            val refererDomain = getDomainList().firstOrNull() ?: "18comic.vip"
            JmConstants.newHtmlImageHeaders(refererDomain)
        }
        val resp = executeWithRetry(
            urlOrPath = imageUrl,
            headers = imageHeaders,
            isImage = true,
            timeoutProfile = JmTimeoutProfile.IMAGE,
        )
        requireImageSuccess(resp)
        return resp.bodyBytes
    }

    override suspend fun fetchDecodedImage(
        imageUrl: String,
        scrambleId: Int?,
        decode: Boolean,
    ): Bitmap {
        val bytes = fetchImageBytes(imageUrl)
        val splitCount = if (decode) JmImageDecoder.calculateSplitCountByUrl(scrambleId, imageUrl) else 0
        return withContext(Dispatchers.Default) {
            JmImageDecoder.decodeBytesToBitmap(bytes, splitCount)
        }
    }

    override suspend fun fetchDecodedImageBytes(
        imageUrl: String,
        scrambleId: Int?,
        decode: Boolean,
        @Suppress("DEPRECATION")
        outputFormat: Bitmap.CompressFormat,
        quality: Int,
    ): ByteArray {
        val bytes = fetchImageBytes(imageUrl)
        val splitCount = if (decode) JmImageDecoder.calculateSplitCountByUrl(scrambleId, imageUrl) else 0
        if (splitCount <= 0) return bytes
        return withContext(Dispatchers.Default) {
            JmImageDecoder.decodeImageBytes(bytes, splitCount, outputFormat, quality)
        }
    }

    protected fun currentTimestampSeconds(): Long = System.currentTimeMillis() / 1000L
}
