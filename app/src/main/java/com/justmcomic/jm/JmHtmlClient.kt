package com.justmcomic.jm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import java.net.URI

/**
 * Web HTML + AJAX client (`JmHtmlClient` / `AsyncJmHtmlClient` equivalent).
 */
class JmHtmlClient(
    config: JmClientConfig = JmClientConfig(),
    transport: JmHttpTransport = OkHttpTransport(config = config),
    okHttpClient: OkHttpClient? = null,
    reauthProvider: (suspend () -> Boolean)? = null,
) : AbstractJmClient(
    config = config,
    transport = if (okHttpClient != null) OkHttpTransport(okHttpClient, config) else transport,
    initialDomains = config.customDomains,
    isApiClient = false,
    reauthProvider = reauthProvider,
) {
    private val domainInitMutex = Mutex()

    @Volatile
    private var skipInitialProbeFromSnapshot: Boolean = false

    fun markInitializedFromSnapshot() {
        skipInitialProbeFromSnapshot = true
    }

    override suspend fun ensureInitialized() {
        if (getDomainList().isNotEmpty()) return
        domainInitMutex.withLock {
            if (getDomainList().isNotEmpty()) return
            if (skipInitialProbeFromSnapshot && getDomainList().isNotEmpty()) return
            if (config.autoSelectBestRoute) {
                val all = runCatching { discoverAllHtmlDomains() }.getOrDefault(emptyList())
                val candidates = all.ifEmpty { listOf(discoverHtmlDomain()) }
                setDomainList(candidates)
                if (candidates.size > 1) {
                    probeHtmlDomainsInternal(waitForAll = false)
                }
            } else {
                val discovered = discoverHtmlDomain()
                setDomainList(listOf(discovered))
            }
        }
    }

    override suspend fun selectBestRoutes(): List<RouteLatency> {
        if (config.customDomains.isEmpty()) {
            val all = runCatching { discoverAllHtmlDomains() }.getOrDefault(emptyList())
            if (all.isNotEmpty()) {
                setDomainList(all)
            } else if (getDomainList().isEmpty()) {
                runCatching { discoverHtmlDomain() }.getOrNull()?.let { setDomainList(listOf(it)) }
            }
        }
        probeHtmlDomainsInternal(waitForAll = true)
        val latencies = getDomainLatencies()
        val failures = getDomainFailCounts(isImage = false)
        return getDomainList().map { domain ->
            RouteLatency(
                domain = domain,
                latencyMs = latencies[domain],
                failCount = failures[domain] ?: 0,
            )
        }
    }

    private sealed interface HtmlProbeEvent {
        data class Result(val ok: Boolean) : HtmlProbeEvent
        data object GraceTimeout : HtmlProbeEvent
    }

    private suspend fun probeHtmlDomainsInternal(
        waitForAll: Boolean = false,
        graceWindowMs: Long = 250L,
    ) {
        val candidates = getDomainList()
        if (candidates.size <= 1) return
        coroutineScope {
            val channel = Channel<Boolean>(Channel.UNLIMITED)
            val jobs = candidates.map { domain ->
                launch {
                    val url = JmTextParser.formatUrl("/", domain)
                    val startNs = System.nanoTime()
                    try {
                        val resp = transport.execute(
                            JmHttpRequest(
                                url = url,
                                headers = JmConstants.newHtmlHeaders(domain),
                                cookies = cookiesMap,
                                timeoutProfile = JmTimeoutProfile.PROBE,
                            )
                        )
                        if (resp.statusCode == 200) {
                            validateHtmlSuccess(resp, "/")
                            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                            val latencyMetric = resp.ttfbMs ?: elapsedMs
                            recordDomainResult(domain, latencyMetric, isImage = false, success = true)
                            channel.trySend(true)
                        } else {
                            recordDomainResult(domain, latencyMs = null, isImage = false, success = false)
                            channel.trySend(false)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        recordDomainResult(domain, latencyMs = null, isImage = false, success = false)
                        channel.trySend(false)
                    }
                }
            }
            var received = 0
            var graceTimerJob: Job? = null
            val graceExpired = CompletableDeferred<Unit>()
            try {
                while (received < jobs.size) {
                    val event = select<HtmlProbeEvent> {
                        channel.onReceive { HtmlProbeEvent.Result(it) }
                        if (graceTimerJob != null) {
                            graceExpired.onAwait { HtmlProbeEvent.GraceTimeout }
                        }
                    }
                    when (event) {
                        is HtmlProbeEvent.Result -> {
                            received++
                            if (event.ok && !waitForAll && graceTimerJob == null) {
                                graceTimerJob = launch(Dispatchers.Default) {
                                    delay(graceWindowMs)
                                    graceExpired.complete(Unit)
                                }
                            }
                        }
                        HtmlProbeEvent.GraceTimeout -> break
                    }
                }
            } finally {
                graceTimerJob?.cancel()
                for (job in jobs) {
                    if (job.isActive) job.cancel()
                }
            }
        }
        reorderDomainsByHealth(isImage = false)
    }

    /**
     * Follows JMComic's permanent redirect URL to obtain a working web URL.
     */
    suspend fun discoverHtmlUrl(): String {
        var currentUrl = JmConstants.JM_REDIRECT_URL
        while (true) {
            val resp = transport.execute(
                JmHttpRequest(
                    url = currentUrl,
                    headers = JmConstants.newHtmlHeaders(),
                    followRedirects = false,
                    timeoutProfile = JmTimeoutProfile.PROBE,
                )
            )
            when (resp.statusCode) {
                301 -> currentUrl = resp.header("Location")
                    ?: throw JmResponseException("301 响应缺少 Location 头", resp.statusCode, currentUrl)
                302 -> return resp.header("Location")
                    ?: throw JmResponseException("302 响应缺少 Location 头", resp.statusCode, currentUrl)
                else -> throw JmResponseException(
                    "请求失败，访问禁漫永久网域获取可用网址，HTTP状态码为: ${resp.statusCode}",
                    resp.statusCode,
                    currentUrl,
                )
            }
        }
    }

    suspend fun discoverHtmlDomain(): String = JmTextParser.parseToJmDomain(discoverHtmlUrl())

    /**
     * Fetches JMComic's publish page to extract all listed web domains.
     */
    suspend fun discoverAllHtmlDomains(): List<String> {
        val resp = transport.execute(
            JmHttpRequest(
                url = JmConstants.JM_PUB_URL,
                headers = JmConstants.newHtmlHeaders(),
                timeoutProfile = JmTimeoutProfile.PROBE,
            )
        )
        if (resp.statusCode != 200) {
            throw JmResponseException(
                "请求失败，访问禁漫发布页获取所有域名，HTTP状态码为: ${resp.statusCode}",
                resp.statusCode,
                resp.url,
            )
        }
        return JmTextParser.analyseJmPubHtml(resp.bodyText)
    }

    override fun prepareHeadersForRequest(
        baseHeaders: Map<String, String>,
        domain: String?,
        isImage: Boolean,
    ): Map<String, String> {
        if (isImage) return baseHeaders
        val resolvedDomain = domain ?: getDomainList().firstOrNull() ?: "18comic.vip"
        return JmConstants.newHtmlHeaders(resolvedDomain) + baseHeaders
    }

    override suspend fun getAlbumDetail(
        albumId: String,
        allowRedirect: Boolean,
        forceRefresh: Boolean,
    ): JmAlbumDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(albumId)
        return cached("html_album:$id", tier = JmCacheTier.DETAIL, forceRefresh = forceRefresh) {
            val resp = getJmHtml("/album/$id")
            JmTextParser.parseHtmlAlbum(resp.bodyText)
        }
    }

    override suspend fun getPhotoDetail(
        photoId: String,
        fetchAlbum: Boolean,
        fetchScrambleId: Boolean,
        forceRefresh: Boolean,
    ): JmPhotoDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(photoId)
        val photo = cached("html_photo:$id", tier = JmCacheTier.DETAIL, forceRefresh = forceRefresh) {
            val resp = getJmHtml("/photo/$id")
            JmTextParser.parseHtmlPhoto(resp.bodyText)
        }
        return if (fetchAlbum) {
            photo.copy(fromAlbum = getAlbumDetail(photo.albumId, forceRefresh = forceRefresh))
        } else {
            photo
        }
    }

    override suspend fun getHomePromote(forceRefresh: Boolean): JmHomePage {
        ensureInitialized()
        return cached("html_home", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml("/")
            JmTextParser.parseHtmlHomePage(resp.bodyText)
        }
    }

    override suspend fun getPromoteList(
        promoteId: String,
        page: Int,
        forceRefresh: Boolean,
    ): JmPromoteListPage {
        ensureInitialized()
        val webPage = if (page <= 0) 1 else page
        return cached("html_promote:$promoteId:$webPage", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml("/promotes/$promoteId", queryParams = mapOf("page" to webPage.toString()))
            JmTextParser.parseHtmlPromoteListPage(resp.bodyText, webPage)
        }
    }

    override suspend fun getLatestComics(page: Int, forceRefresh: Boolean): JmPromoteListPage {
        ensureInitialized()
        val webPage = if (page <= 0) 1 else page
        return cached("html_latest:$webPage", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml(
                path = API_CATEGORY,
                queryParams = mapOf("o" to JmOrderBy.LATEST.value, "page" to webPage.toString()),
            )
            JmTextParser.parseHtmlPromoteListPage(resp.bodyText, webPage, JmConstants.PAGE_SIZE_SEARCH)
        }
    }

    override suspend fun getSerialization(
        type: JmSerializationType,
        date: Int,
        page: Int,
        forceRefresh: Boolean,
    ): JmPromoteListPage {
        ensureInitialized()
        return cached("html_serialization:$date:$page", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml("/serialization/$date", queryParams = mapOf("page" to page.toString()))
            JmTextParser.parseHtmlPromoteListPage(resp.bodyText, page)
        }
    }

    override suspend fun getHotTags(forceRefresh: Boolean): List<String> =
        getHomePromote(forceRefresh = forceRefresh).hotTags

    override suspend fun likeAlbum(albumId: String): JmLikeResult {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val resp = executeWithRetry(
            urlOrPath = API_VOTE_ALBUM,
            method = JmHttpRequest.Method.POST,
            headers = mapOf(
                "accept" to "application/json, text/javascript, */*; q=0.01",
                "x-requested-with" to "XMLHttpRequest",
            ),
            formBody = mapOf(
                "album_id" to aid,
                "vote" to "likes",
            ),
            retryTimesOverride = 0,
        )
        requireHttpSuccess(resp)
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        return JmTextParser.parseHtmlVoteAlbumResult(jsonObj)
    }

    override suspend fun search(
        searchQuery: String,
        page: Int,
        target: JmSearchTarget,
        orderBy: JmOrderBy,
        time: JmTimeRange,
        category: JmCategory,
        subCategory: String?,
        year: Int?,
        month: Int?,
        forceRefresh: Boolean,
    ): JmSearchPage {
        if (orderBy == JmOrderBy.OLD) {
            throw UnsupportedOperationException("最旧排序 (JmOrderBy.OLD) 仅移动端 API 客户端支持")
        }
        ensureInitialized()
        val cacheKey = "html_search:$searchQuery:$page:${target.mainTag}:${orderBy.value}:${time.value}:${category.value}:$subCategory:$year:$month"
        return cached(cacheKey, tier = JmCacheTier.SEARCH, forceRefresh = forceRefresh) {
            val path = buildCategoryPath(API_SEARCH, category, subCategory)
            val query = buildMap {
                put("main_tag", target.mainTag.toString())
                put("search_query", searchQuery)
                put("page", page.toString())
                put("o", orderBy.value)
                put("t", if (year != null) "c" else time.value)
                if (year != null) {
                    put("y", year.toString())
                    put("mo", month?.toString() ?: "0")
                }
            }
            val resp = getJmHtml(
                path = path,
                queryParams = query,
            )
            if (resp.redirectCount != 0 && "/album/" in resp.url) {
                JmSearchPage.wrapSingleAlbum(JmTextParser.parseHtmlAlbum(resp.bodyText), page)
            } else {
                JmTextParser.parseHtmlSearchPage(resp.bodyText, page)
            }
        }
    }

    override suspend fun categoriesFilter(
        page: Int,
        time: JmTimeRange,
        category: JmCategory,
        orderBy: JmOrderBy,
        subCategory: String?,
        forceRefresh: Boolean,
    ): JmCategoryPage {
        ensureInitialized()
        val path = buildCategoryPath(API_CATEGORY, category, subCategory)
        val cacheKey = "html_categories:$path:$page:${orderBy.value}:${time.value}"
        return cached(cacheKey, tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml(
                path = path,
                queryParams = mapOf(
                    "page" to page.toString(),
                    "o" to orderBy.value,
                    "t" to time.value,
                ),
            )
            JmTextParser.parseHtmlCategoryPage(resp.bodyText, page)
        }
    }

    override suspend fun getWeek(forceRefresh: Boolean): JmWeekInfo {
        ensureInitialized()
        return cached("html_week_info", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val resp = getJmHtml(API_WEEK)
            JmTextParser.parseHtmlWeekInfo(resp.bodyText)
        }
    }

    override suspend fun weekFilter(
        categoryId: String?,
        weekType: String,
        page: Int,
        forceRefresh: Boolean,
    ): JmWeekPage {
        require(page >= 1) { "页码必须大于等于 1: $page" }
        if (page > 1) return JmWeekPage(emptyList(), 0, page)
        ensureInitialized()
        val cacheKey = "html_week_filter:${categoryId.orEmpty()}:$weekType:$page"
        return cached(cacheKey, tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val path = if (!categoryId.isNullOrBlank()) "$API_WEEK/$categoryId" else API_WEEK
            val query = if (weekType.isNotBlank()) mapOf("type" to weekType) else emptyMap()
            val resp = getJmHtml(path, query)
            JmTextParser.parseHtmlWeekPage(resp.bodyText, page)
        }
    }

    override suspend fun albumTracking(
        page: Int,
        username: String,
    ): JmTrackingPage {
        require(page >= 1) { "页码必须大于等于 1: $page" }
        return withSingleReauth {
            ensureInitialized()
            val user = username.ifBlank { currentUsername }
                ?: throw JmException("读取追更列表需要传入 username，或者先调用 login 方法")
            val path = "/user/$user/tracking"
            val query = if (page > 1) mapOf("page" to page.toString()) else emptyMap()
            val resp = getJmHtml(path, query)
            raiseIfAuthExpired(resp, path)
            JmTextParser.parseHtmlTrackingPage(resp.bodyText, page)
        }
    }

    override suspend fun isAlbumTracked(albumId: String): Boolean {
        throw UnsupportedOperationException("查询追更状态仅移动端 API 客户端支持")
    }

    override suspend fun toggleAlbumTracking(albumId: String): Boolean {
        throw UnsupportedOperationException("切换追更状态仅移动端 API 客户端支持")
    }

    override suspend fun getUserProfile(
        userId: String?,
        username: String,
    ): JmUserProfile = withSingleReauth {
        ensureInitialized()
        val user = username.ifBlank { currentUsername }
            ?: throw JmException("读取用户资料需要传入 username，或者先调用 login 方法")
        val path = "/user/$user"
        val resp = getJmHtml(path)
        raiseIfAuthExpired(resp, path)
        JmTextParser.parseHtmlUserProfile(resp.bodyText)
    }

    override suspend fun deleteComment(commentId: String, albumId: String?): Boolean {
        throw UnsupportedOperationException("删除评论仅移动端 API 客户端支持")
    }

    override suspend fun getFavoriteTags(): List<String> {
        throw UnsupportedOperationException("收藏标签仅移动端 API 客户端支持")
    }

    override suspend fun updateFavoriteTags(tags: List<String>, remove: Boolean): Boolean {
        throw UnsupportedOperationException("修改收藏标签仅移动端 API 客户端支持")
    }

    override suspend fun getNovelDetail(novelId: String): JmNovelDetail {
        throw UnsupportedOperationException("禁漫小说仅移动端 API 客户端支持")
    }

    override suspend fun getNovelChapter(ncid: String, lang: String?): JmNovelChapterContent {
        throw UnsupportedOperationException("禁漫小说章节仅移动端 API 客户端支持")
    }

    override suspend fun getNovels(
        orderBy: JmOrderBy,
        time: JmTimeRange,
        forceRefresh: Boolean,
    ): JmNovelPage {
        throw UnsupportedOperationException("小说列表仅支持 API 模式，请在设置中切换")
    }

    override suspend fun searchNovels(
        searchQuery: String,
        forceRefresh: Boolean,
    ): JmNovelPage {
        throw UnsupportedOperationException("小说搜索仅支持 API 模式，请在设置中切换")
    }

    override suspend fun login(username: String, password: String): JmLoginResult {
        ensureInitialized()
        val reqCookies = cookiesMap.filterKeys { it != "AVS" }
        val resp = executeWithRetry(
            urlOrPath = "/login",
            method = JmHttpRequest.Method.POST,
            formBody = mapOf(
                "username" to username,
                "password" to password,
                "id_remember" to "on",
                "login_remember" to "on",
                "submit_login" to "",
            ),
            cookiesOverride = reqCookies,
            followRedirects = false,
        )
        if (resp.statusCode != 200) {
            val location = resp.header("Location")
            val suffix = if (location != null) "（重定向至 $location，请更换可用网页域名或改用 API 客户端）" else ""
            throw JmResponseException("登录失败，状态码为${resp.statusCode}$suffix", resp.statusCode, resp.url)
        }
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        val status = (jsonObj["status"] as? JsonPrimitive)?.intOrNull
        if (status != 1) {
            val errMsg = (jsonObj["errors"] as? JsonArray)
                ?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?: (jsonObj["msg"] as? JsonPrimitive)?.contentOrNull
                ?: "登录失败"
            throw JmResponseException("登录失败：$errMsg", resp.statusCode, resp.url)
        }
        val avs = resp.cookies["AVS"]
        if (avs.isNullOrBlank()) {
            throw JmResponseException("登录失败：响应未返回有效 AVS", resp.statusCode, resp.url)
        }
        val mergedCookies = reqCookies + resp.cookies
        cookiesMap = mergedCookies
        currentUsername = username
        return JmLoginResult(
            username = username,
            avs = avs,
            cookies = mergedCookies,
        )
    }

    override suspend fun favoriteFolder(
        page: Int,
        orderBy: JmFavoriteOrderBy,
        folderId: String,
        username: String,
    ): JmFavoritePage {
        ensureInitialized()
        val user = resolveUsername(username, "favoriteFolder")
        val path = "/user/$user/favorite/albums"
        return withSingleReauth {
            val resp = getJmHtml(
                path = path,
                queryParams = mapOf(
                    "page" to page.toString(),
                    "o" to orderBy.value,
                    "folder" to folderId,
                ),
            )
            raiseIfAuthExpired(resp, path)
            JmTextParser.parseHtmlFavoritePage(resp.bodyText, page)
        }
    }

    override suspend fun addFavoriteAlbum(
        albumId: String,
        folderId: String,
        rollbackWhenMismatch: Boolean,
    ) {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val path = "/ajax/favorite_album"
        withSingleReauth {
            val resp = executeWithRetry(
                urlOrPath = path,
                method = JmHttpRequest.Method.POST,
                formBody = mapOf("album_id" to aid, "fid" to folderId),
            )
            checkAjaxFavoriteResp(resp, path, JmTextParser.HTML_AJAX_ADD_FAVORITE_AUTH_MSG)
        }
    }

    override suspend fun deleteFavoriteAlbum(
        albumId: String,
        folderId: String,
        rollbackWhenMismatch: Boolean,
    ) {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val path = "/ajax/delete_favorite_album"
        withSingleReauth {
            val resp = executeWithRetry(
                urlOrPath = path,
                method = JmHttpRequest.Method.POST,
                formBody = mapOf("album_id" to aid),
            )
            checkAjaxFavoriteResp(resp, path, JmTextParser.HTML_AJAX_DEL_FAVORITE_AUTH_MSG)
        }
    }

    override suspend fun createFavoriteFolder(folderName: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf("addfolder-name" to folderName),
            username = username,
            methodName = "createFavoriteFolder",
            retryTimesOverride = 0,
        )
    }

    override suspend fun renameFavoriteFolder(folderId: String, folderName: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf("editfolder-fid" to folderId, "editfolder-name" to folderName),
            username = username,
            methodName = "renameFavoriteFolder",
        )
    }

    override suspend fun deleteFavoriteFolder(folderId: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf("deletefolder-name" to folderId),
            username = username,
            methodName = "deleteFavoriteFolder",
        )
    }

    override suspend fun moveFavoriteAlbum(albumId: String, folderId: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf(
                "movefolder-fid" to folderId,
                "movefolder-aid" to JmTextParser.parseToJmId(albumId),
            ),
            username = username,
            methodName = "moveFavoriteAlbum",
        )
    }

    override suspend fun albumComments(
        jmId: String,
        page: Int,
        series: Int,
        withAdWcm: Int,
        needTotal: Boolean,
    ): JmCommentPage {
        ensureInitialized()
        val resp = executeWithRetry(
            urlOrPath = API_ALBUM_PAGINATION,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf(
                "video_id" to JmTextParser.parseToJmId(jmId),
                "page" to page.toString(),
                "series" to series.toString(),
                "with_ad_wcm" to withAdWcm.toString(),
            ),
        )
        requireHttpSuccess(resp)
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        val parsed = JmTextParser.parseHtmlCommentPage(jsonObj, page)
        return if (needTotal) {
            val album = getAlbumDetail(jmId)
            parsed.copy(total = album.commentCount)
        } else {
            parsed
        }
    }

    override suspend fun forumComments(page: Int, withAdWcm: Int): JmCommentPage {
        ensureInitialized()
        val resp = executeWithRetry(
            urlOrPath = API_FORUM,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf(
                "page" to page.toString(),
                "with_ad_wcm" to withAdWcm.toString(),
            ),
        )
        requireHttpSuccess(resp)
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        return JmTextParser.parseHtmlCommentPage(jsonObj, page)
    }

    override suspend fun postComment(
        albumOrPhotoId: String,
        comment: String,
        commentId: String?,
        isSpoiler: Boolean,
        originator: String,
    ): JmCommentSubmitResult {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumOrPhotoId)
        val form = LinkedHashMap<String, String>()
        form["video_id"] = aid
        form["comment"] = comment
        form["originator"] = originator
        if (commentId != null) {
            form["comment_id"] = commentId
            form["is_reply"] = "1"
            form["forum_subject"] = "1"
        } else {
            form["status"] = if (isSpoiler) "true" else "false"
        }
        val path = "/ajax/album_comment"
        return withSingleReauth {
            val resp = executeWithRetry(
                urlOrPath = path,
                method = JmHttpRequest.Method.POST,
                formBody = form,
                retryTimesOverride = 0,
            )
            raiseIfAuthExpired(resp, path)
            requireHttpSuccess(resp)
            val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
            val errFlag = (jsonObj["err"] as? JsonPrimitive)?.contentOrNull
            if (errFlag != "false") {
                val msg = JmTextParser.parseAjaxAlertMsg((jsonObj["msg"] as? JsonPrimitive)?.contentOrNull)
                if (JmTextParser.HTML_AJAX_COMMENT_AUTH_MSG in msg) {
                    throw JmAuthExpiredException(msg, resp.statusCode, resp.url)
                }
                throw JmResponseException(msg, resp.statusCode, resp.url)
            }
            JmCommentSubmitResult(
                cid = (jsonObj["cid"] as? JsonPrimitive)?.contentOrNull,
                message = (jsonObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }
    }

    override suspend fun getDaily(userId: String?, dailyId: String?): JmDailyInfo {
        ensureInitialized()
        val resolvedDailyId = resolveDailyId(dailyId)
        val resp = executeWithRetry(
            urlOrPath = "/ajax/user_daily_event",
            queryParams = mapOf("daily_id" to resolvedDailyId),
        )
        requireHttpSuccess(resp)
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        return JmTextParser.parseHtmlDailyInfo(jsonObj).copy(dailyId = resolvedDailyId)
    }

    override suspend fun dailyCheckin(
        dailyId: String?,
        userId: String?,
        oldStep: Int,
        date: String?,
    ): JmDailyCheckinResult {
        require(date.isNullOrBlank()) { "补签 (date 参数) 仅移动端 API 客户端支持" }
        return withSingleReauth {
            ensureInitialized()
            val resolvedDailyId = resolveDailyId(dailyId)
            val resp = executeWithRetry(
                urlOrPath = API_DAILY_SIGN,
                method = JmHttpRequest.Method.POST,
                formBody = mapOf(
                    "daily_id" to resolvedDailyId,
                    "oldStep" to oldStep.toString(),
                ),
                retryTimesOverride = 0,
            )
            raiseIfAuthExpired(resp, API_DAILY_SIGN)
            if (resp.statusCode != 200) {
                throw JmResponseException("签到请求失败，HTTP状态码: ${resp.statusCode}", resp.statusCode, resp.url)
            }
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        val statusVal = (jsonObj["status"] as? JsonPrimitive)?.intOrNull
        val errorVal = (jsonObj["error"] as? JsonPrimitive)?.contentOrNull
        val msg = (jsonObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()

        val checkinStatus = when {
            statusVal == 1 -> JmCheckinStatus.SUCCESS
            errorVal == "finished" ||
                (statusVal == 0 && JmConstants.DAILY_ALREADY_CHECKED_IN_KEYWORDS.any { it in msg }) ->
                JmCheckinStatus.ALREADY_CHECKED_IN
            else -> throw JmResponseException(
                "签到失败：${msg.ifEmpty { errorVal ?: statusVal?.toString().orEmpty() }}",
                resp.statusCode,
                resp.url,
            )
        }
            JmDailyCheckinResult(status = checkinStatus, message = msg)
        }
    }

    // ==================== Private HTML Helpers ====================

    private suspend fun resolveDailyId(dailyId: String?): String {
        if (!dailyId.isNullOrBlank()) return dailyId
        val homeResp = getJmHtml("/")
        return JmTextParser.parseDailyId(homeResp.bodyText)
            ?: throw JmException("未能从首页获取到 daily_id，请手动传入 dailyId 参数")
    }

    private fun resolveUsername(username: String, methodName: String): String {
        if (username.isNotBlank()) return username
        return currentUsername
            ?: throw JmException("${methodName}方法需要传 username 参数或先调用 login 方法")
    }

    private suspend fun editFavoriteFolder(
        formBody: Map<String, String>,
        username: String,
        methodName: String,
        retryTimesOverride: Int? = null,
    ) {
        ensureInitialized()
        val user = resolveUsername(username, methodName)
        val path = "/user/$user/favorite/albums"
        withSingleReauth {
            val resp = executeWithRetry(
                urlOrPath = path,
                method = JmHttpRequest.Method.POST,
                formBody = formBody,
                retryTimesOverride = retryTimesOverride,
            )
            raiseIfAuthExpired(resp, path)
            if (resp.statusCode != 200) {
                throw JmResponseException("收藏夹操作失败，状态码为${resp.statusCode}", resp.statusCode, resp.url)
            }
            val (errorMsg, hasSuccess) = JmTextParser.parseHtmlFavoriteToastr(resp.bodyText)
            if (errorMsg != null) {
                throw JmResponseException(errorMsg, resp.statusCode, resp.url)
            }
            if (!hasSuccess) {
                throw JmResponseException("收藏夹操作失败（请检查参数是否合法，例如目标 folderId 不能为 0）", resp.statusCode, resp.url)
            }
        }
    }

    private fun checkAjaxFavoriteResp(resp: JmHttpResponse, path: String, authKeyword: String) {
        raiseIfAuthExpired(resp, path)
        val jsonObj = JmTextParser.tryParseJsonObject(resp.bodyText)
        val status = (jsonObj["status"] as? JsonPrimitive)?.intOrNull
        if (status != 1) {
            val errorMsg = JmTextParser.parseAjaxAlertMsg((jsonObj["msg"] as? JsonPrimitive)?.contentOrNull)
            if (authKeyword in errorMsg) {
                throw JmAuthExpiredException(errorMsg, resp.statusCode, resp.url)
            }
            throw JmResponseException(errorMsg, resp.statusCode, resp.url)
        }
    }

    private suspend fun getJmHtml(
        path: String,
        queryParams: Map<String, String> = emptyMap(),
    ): JmHttpResponse {
        val resp = executeWithRetry(urlOrPath = path, queryParams = queryParams)
        if (resp.statusCode != 200) {
            val special = JmConstants.JM_ERROR_STATUS_CODE[resp.statusCode]
            val msg = if (special != null) {
                "请求失败，响应状态码为${resp.statusCode}，原因为: [$special], URL=[${resp.url}]"
            } else {
                "请求失败，响应状态码为${resp.statusCode}，URL=[${resp.url}]"
            }
            throw JmResponseException(msg, resp.statusCode, resp.url, resp.bodyText)
        }
        validateHtmlSuccess(resp, path)
        return resp
    }

    private fun requireHttpSuccess(resp: JmHttpResponse) {
        if (resp.statusCode != 200 || resp.bodyBytes.isEmpty()) {
            throw JmResponseException(
                message = "请求失败 (http=${resp.statusCode}): ${JmTextParser.limitText(resp.bodyText, 200)}",
                httpCode = resp.statusCode,
                url = resp.url,
                responseBody = resp.bodyText,
            )
        }
    }

    private fun raiseIfAuthExpired(resp: JmHttpResponse, reqUrl: String) {
        val reqPath = extractPath(reqUrl)
        if (reqPath == "/login") return
        val respPath = extractPath(resp.url)
        if (respPath == "/login") {
            throw JmAuthExpiredException(
                message = "未登录或登录状态已失效，请求 [$reqUrl] 被重定向到登录页 [${resp.url}]",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }
    }

    private fun validateHtmlSuccess(resp: JmHttpResponse, reqPath: String) {
        val html = resp.bodyText
        if (html.length <= 500) {
            for ((snippet, reason) in JmConstants.JM_ERROR_RESPONSE_TEXT) {
                if (snippet in html) {
                    throw JmResponseException("$reason($snippet): ${resp.url}", resp.statusCode, resp.url, html)
                }
            }
        }
        if (resp.redirectCount == 0 || "/error/" !in resp.url) return

        val respPath = extractPath(resp.url)
        val reqClean = reqPath.trimEnd('/')
        when {
            respPath.endsWith("/error/album_missing") && !reqClean.endsWith("/error/album_missing") -> {
                val id = runCatching { JmTextParser.parseToJmId(reqPath) }.getOrDefault(reqPath)
                throw JmMissingContentException(
                    jmId = id,
                    message = "请求的本子/章节不存在！($id)",
                    httpCode = resp.statusCode,
                    url = resp.url,
                )
            }
            respPath.endsWith("/error/user_missing") && !reqClean.endsWith("/error/user_missing") ->
                throw JmResponseException("此用戶名稱不存在，或者你没有登录，請再次確認使用名稱", resp.statusCode, resp.url)
            respPath.endsWith("/error/invalid_module") && !reqClean.endsWith("/error/invalid_module") ->
                throw JmResponseException("發生了無法預期的錯誤。若問題持續發生，請聯繫客服支援", resp.statusCode, resp.url)
        }
    }

    private fun buildCategoryPath(base: String, category: JmCategory, subCategory: String?): String {
        if (category == JmCategory.ALL) return base
        return if (subCategory.isNullOrBlank()) {
            "$base/${category.value}"
        } else {
            "$base/${category.value}/sub/$subCategory"
        }
    }

    private fun extractPath(rawUrl: String): String = try {
        URI(rawUrl).path.orEmpty().trimEnd('/')
    } catch (_: Exception) {
        rawUrl.substringBefore('?').trimEnd('/')
    }

    companion object {
        const val API_SEARCH = "/search/photos"
        const val API_CATEGORY = "/albums"
        const val API_WEEK = "/week"
        const val API_DAILY_SIGN = "/ajax/user_daily_sign"
        const val API_ALBUM_PAGINATION = "/ajax/album_pagination"
        const val API_FORUM = "/ajax/forum_more"
        const val API_VOTE_ALBUM = "/ajax/vote_album"
    }
}
