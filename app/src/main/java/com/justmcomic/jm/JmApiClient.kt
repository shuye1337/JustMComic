package com.justmcomic.jm

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Mobile app encrypted API client (`JmApiClient` / `AsyncJmApiClient` equivalent).
 */
class JmApiClient(
    config: JmClientConfig = JmClientConfig(),
    transport: JmHttpTransport = OkHttpTransport(config = config),
    okHttpClient: OkHttpClient? = null,
    reauthProvider: (suspend () -> Boolean)? = null,
) : AbstractJmClient(
    config = config,
    transport = if (okHttpClient != null) OkHttpTransport(okHttpClient, config) else transport,
    initialDomains = config.customDomains.ifEmpty { JmConstants.DEFAULT_DOMAIN_API_LIST.shuffled() },
    isApiClient = true,
    reauthProvider = reauthProvider,
) {
    private val initMutex = Mutex()
    private val scrambleCache = ConcurrentHashMap<String, String>()

    @Volatile
    private var initialized = false

    @Volatile
    private var appVersion: String = JmConstants.DEFAULT_APP_VERSION

    @Volatile
    private var cachedFixedAuth: Triple<Long, String, String>? = null

    @Volatile
    private var jwtToken: String? = config.initialJwtToken?.takeIf { it.isNotBlank() }

    override fun getJwtToken(): String? = jwtToken

    override fun setJwtToken(token: String?) {
        jwtToken = token?.takeIf { it.isNotBlank() }
    }

    override suspend fun ensureInitialized() {
        var settingAppliedFromProbe = false
        if (!initialized) {
            initMutex.withLock {
                if (!initialized) {
                    if (config.autoUpdateDomain && config.customDomains.isEmpty()) {
                        val updated = fetchLatestApiDomains()
                        if (updated.isNotEmpty()) {
                            setDomainList(updated)
                        }
                    }
                    if (config.autoSelectBestRoute && getDomainList().size > 1) {
                        val best = probeApiDomainsInternal()
                        if (best != null) {
                            applySettingResponse(best.first, best.second)
                            settingAppliedFromProbe = true
                        }
                    }
                    initialized = true
                }
            }
        }
        if (config.requireCookies && cookiesMap.isEmpty() && !settingAppliedFromProbe) {
            initMutex.withLock {
                if (cookiesMap.isEmpty()) {
                    val (_, rawResp) = requestSettingInternal()
                    if (rawResp.cookies.isNotEmpty()) {
                        cookiesMap = rawResp.cookies
                    }
                }
            }
        }
    }

    override suspend fun selectBestRoutes(): List<RouteLatency> {
        if (config.autoUpdateDomain && config.customDomains.isEmpty()) {
            val updated = fetchLatestApiDomains()
            if (updated.isNotEmpty()) {
                setDomainList(updated)
            }
        }
        val best = probeApiDomainsInternal()
        if (best != null) {
            applySettingResponse(best.first, best.second)
        }
        probeImageDomainsInternal()
        return getDomainList().map { domain ->
            RouteLatency(
                domain = domain,
                latencyMs = domainLatencyMs[domain],
                failCount = domainFailCounts[domain] ?: 0,
            )
        }
    }

    private suspend fun probeApiDomainsInternal(): Pair<JmHttpResponse, JsonObject>? {
        val candidates = getDomainList()
        if (candidates.isEmpty()) return null
        val (ts, headers) = buildHeadersAndTs(API_SETTING, includeAuth = false)
        val results = coroutineScope {
            candidates.map { domain ->
                async {
                    val url = JmTextParser.formatUrl(API_SETTING, domain)
                    val startNs = System.nanoTime()
                    try {
                        val resp = transport.execute(
                            JmHttpRequest(
                                url = url,
                                method = JmHttpRequest.Method.GET,
                                headers = headers,
                                // Probe anonymously so route latency checks never leak or disturb logged-in cookies.
                                cookies = emptyMap(),
                            )
                        )
                        validateResponseForRetry(resp, isImage = false, ts = ts)
                        val decoded = decodeAndValidateApiResponse(resp, ts) as? JsonObject
                            ?: throw JmResponseException("setting 响应不是 JSON 对象", resp.statusCode, resp.url)
                        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        recordDomainResult(domain, elapsedMs, isImage = false, success = true)
                        Triple(elapsedMs, resp, decoded)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        recordDomainResult(domain, latencyMs = null, isImage = false, success = false)
                        null
                    }
                }
            }.awaitAll()
        }
        reorderDomainsByHealth(isImage = false)
        return results.filterNotNull().minByOrNull { it.first }?.let { it.second to it.third }
    }

    private suspend fun probeImageDomainsInternal() {
        val candidates = getImageDomainList()
        if (candidates.size <= 1) return
        val imageHeaders = JmConstants.APP_HEADERS_TEMPLATE + JmConstants.APP_HEADERS_IMAGE
        coroutineScope {
            candidates.map { domain ->
                async {
                    val url = JmTextParser.formatUrl("/media/albums/blank.jpg", domain)
                    val startNs = System.nanoTime()
                    try {
                        val resp = transport.execute(
                            JmHttpRequest(
                                url = url,
                                method = JmHttpRequest.Method.GET,
                                headers = imageHeaders,
                            )
                        )
                        if (resp.statusCode in 200..399) {
                            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                            recordDomainResult(domain, elapsedMs, isImage = true, success = true)
                        } else {
                            recordDomainResult(domain, latencyMs = null, isImage = true, success = false)
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        recordDomainResult(domain, latencyMs = null, isImage = true, success = false)
                    }
                }
            }.awaitAll()
        }
        reorderDomainsByHealth(isImage = true)
    }

    private fun applySettingResponse(resp: JmHttpResponse, jsonObj: JsonObject): JmSettingResult {
        val imgHost = (jsonObj["img_host"] as? JsonPrimitive)?.contentOrNull
        if (config.autoUpdateDomain) {
            registerImageDomainFirst(imgHost)
        }
        val jm3Version = (jsonObj["jm3_version"] as? JsonPrimitive)?.contentOrNull
        if (
            config.useNewerAppVersion &&
            !jm3Version.isNullOrBlank() &&
            JmTextParser.compareVersions(jm3Version, appVersion) > 0
        ) {
            appVersion = jm3Version
            cachedFixedAuth = null
        }
        if (config.requireCookies && cookiesMap.isEmpty() && resp.cookies.isNotEmpty()) {
            cookiesMap = resp.cookies
        }
        return JmSettingResult(imgHost = imgHost, jm3Version = jm3Version, rawJson = jsonObj)
    }

    /**
     * Fetches the latest API domain list from BytePlus TOS domain servers.
     */
    suspend fun fetchLatestApiDomains(): List<String> {
        for (serverUrl in JmConstants.API_URL_DOMAIN_SERVER_LIST.shuffled()) {
            try {
                val resp = transport.execute(JmHttpRequest(url = serverUrl))
                val cleaned = resp.bodyText.dropWhile { it.code > 0x7F }
                if (cleaned.isBlank()) continue
                val decoded = JmCrypto.decodeRespData(cleaned, "", JmConstants.API_DOMAIN_SERVER_SECRET)
                val jsonObj = JmTextParser.tryParseJsonObject(decoded)
                val serverList = (jsonObj["Server"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                if (serverList.isNotEmpty()) {
                    return serverList
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }
        }
        return emptyList()
    }

    /**
     * Calls `/setting` to refresh `img_host`, `jm3_version`, and anonymous session cookies.
     */
    suspend fun setting(): JmSettingResult {
        ensureInitialized()
        return requestSettingInternal().first
    }

    private suspend fun requestSettingInternal(): Pair<JmSettingResult, JmHttpResponse> {
        val (resp, jsonObj) = requestApiObject(API_SETTING)
        val result = applySettingResponse(resp, jsonObj)
        return result to resp
    }

    override suspend fun getAlbumDetail(albumId: String, allowRedirect: Boolean): JmAlbumDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(albumId)
        val album = cached("album:$id") {
            val (resp, dataObj) = requestApiObject(
                path = API_ALBUM,
                queryParams = mapOf("id" to id),
            )
            if (!dataObj.containsKey("name") || dataObj["name"] !is JsonPrimitive) {
                throw JmMissingContentException(
                    jmId = id,
                    message = "请求的本子不存在！($id)",
                    httpCode = resp.statusCode,
                    url = resp.url,
                )
            }
            JmTextParser.parseApiAlbum(dataObj)
        }
        if (allowRedirect && album.seriesId !in setOf("0", "", album.albumId)) {
            return getAlbumDetail(album.seriesId, allowRedirect = false)
        }
        return album
    }

    override suspend fun getPhotoDetail(
        photoId: String,
        fetchAlbum: Boolean,
        fetchScrambleId: Boolean,
    ): JmPhotoDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(photoId)
        val basePhoto = cached("photo:$id") {
            val (resp, dataObj) = requestApiObject(
                path = API_CHAPTER,
                queryParams = mapOf("id" to id),
            )
            if (!dataObj.containsKey("name") || dataObj["name"] !is JsonPrimitive) {
                throw JmMissingContentException(
                    jmId = id,
                    message = "请求的章节不存在！($id)",
                    httpCode = resp.statusCode,
                    url = resp.url,
                )
            }
            val imageDomain = getImageDomainList().randomOrNull()
                ?: JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.first()
            JmTextParser.parseApiPhoto(dataObj, imageDomain)
        }

        if (!fetchAlbum && !fetchScrambleId) {
            return basePhoto
        }

        return coroutineScope {
            val albumDeferred = if (fetchAlbum) async { getAlbumDetail(basePhoto.albumId) } else null
            val scrambleDeferred = if (fetchScrambleId) async { getScrambleId(basePhoto.photoId, basePhoto.albumId) } else null

            basePhoto.copy(
                fromAlbum = albumDeferred?.await() ?: basePhoto.fromAlbum,
                scrambleId = scrambleDeferred?.await() ?: basePhoto.scrambleId,
            )
        }
    }

    suspend fun getScrambleId(photoId: String, albumId: String? = null): String {
        scrambleCache[photoId]?.let { return it }
        if (albumId != null) {
            scrambleCache[albumId]?.let { return it }
        }
        val scrambleId = fetchScrambleId(photoId)
        scrambleCache[photoId] = scrambleId
        if (albumId != null) {
            scrambleCache[albumId] = scrambleId
        }
        return scrambleId
    }

    suspend fun fetchScrambleId(photoId: String): String {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(photoId)
        val (ts, headers) = buildHeadersAndTs(API_SCRAMBLE)
        val resp = executeWithRetry(
            urlOrPath = API_SCRAMBLE,
            headers = headers,
            queryParams = mapOf(
                "id" to id,
                "mode" to "vertical",
                "page" to "0",
                "app_img_shunt" to "1",
                "express" to "off",
                "v" to ts,
            ),
            ts = ts,
        )
        return JmTextParser.parseScrambleIdFromHtml(resp.bodyText)
            ?: JmConstants.SCRAMBLE_220980.toString()
    }

    override suspend fun search(
        searchQuery: String,
        page: Int,
        target: JmSearchTarget,
        orderBy: JmOrderBy,
        time: JmTimeRange,
        category: JmCategory,
        subCategory: String?,
    ): JmSearchPage {
        ensureInitialized()
        val cacheKey = "search:$searchQuery:$page:${target.mainTag}:${orderBy.value}:${time.value}"
        return cached(cacheKey) {
            val (_, dataObj) = requestApiObject(
                path = API_SEARCH,
                queryParams = mapOf(
                    "main_tag" to target.mainTag.toString(),
                    "search_query" to searchQuery,
                    "page" to page.toString(),
                    "o" to orderBy.value,
                    "t" to time.value,
                ),
            )
            val redirectAid = (dataObj["redirect_aid"] as? JsonPrimitive)?.contentOrNull
            if (!redirectAid.isNullOrBlank()) {
                return@cached JmSearchPage.wrapSingleAlbum(getAlbumDetail(redirectAid), page)
            }
            JmTextParser.parseApiSearchPage(dataObj, page)
        }
    }

    override suspend fun categoriesFilter(
        page: Int,
        time: JmTimeRange,
        category: JmCategory,
        orderBy: JmOrderBy,
        subCategory: String?,
    ): JmCategoryPage {
        ensureInitialized()
        val o = if (time != JmTimeRange.ALL) "${orderBy.value}_${time.value}" else orderBy.value
        val (_, dataObj) = requestApiObject(
            path = API_CATEGORIES_FILTER,
            queryParams = mapOf(
                "page" to page.toString(),
                "order" to "",
                "c" to category.value,
                "o" to o,
            ),
        )
        return JmTextParser.parseApiSearchPage(dataObj, page)
    }

    override suspend fun login(username: String, password: String): JmLoginResult {
        ensureInitialized()
        val reqCookies = cookiesMap.filterKeys { it != "AVS" }
        val (resp, dataObj) = requestApiObject(
            path = API_LOGIN,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf(
                "username" to username,
                "password" to password,
            ),
            cookiesOverride = reqCookies,
        )
        val avs = (dataObj["s"] as? JsonPrimitive)?.contentOrNull
        if (avs.isNullOrBlank()) {
            throw JmResponseException(
                message = "登录失败：响应未返回有效 AVS",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }
        val mergedCookies = reqCookies + resp.cookies + ("AVS" to avs)
        cookiesMap = mergedCookies
        jwtToken = (dataObj["jwttoken"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        currentUsername = username
        currentUserId = (dataObj["uid"] as? JsonPrimitive)?.contentOrNull
        return JmTextParser.parseApiLoginResult(username, dataObj, mergedCookies)
    }

    override suspend fun favoriteFolder(
        page: Int,
        orderBy: JmFavoriteOrderBy,
        folderId: String,
        username: String,
    ): JmFavoritePage {
        ensureInitialized()
        val (_, dataObj) = requestApiObject(
            path = API_FAVORITE,
            queryParams = mapOf(
                "page" to page.toString(),
                "folder_id" to folderId,
                "o" to orderBy.value,
            ),
        )
        return JmTextParser.parseApiFavoritePage(dataObj, page)
    }

    /**
     * Toggles favorite state via `POST /favorite` (mobile API is a non-idempotent toggle, so retries are disabled).
     */
    suspend fun toggleFavoriteAlbum(
        albumId: String,
        expectedType: String? = null,
        rollbackWhenMismatch: Boolean = true,
    ): JmFavoriteToggleResult {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val (resp, dataObj) = requestApiObject(
            path = API_FAVORITE,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf("aid" to aid),
            retryTimesOverride = 0,
        )
        requireStatusOk(resp, dataObj)

        val status = (dataObj["status"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val actualType = (dataObj["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val msg = (dataObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()

        if (expectedType == null || actualType == expectedType) {
            return JmFavoriteToggleResult(status = status, type = actualType, message = msg)
        }

        if (!rollbackWhenMismatch || actualType !in setOf("add", "remove")) {
            throw JmResponseException(
                message = "收藏操作不符合预期，期望 [$expectedType]，实际为 [$actualType]: $msg",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }

        val (rbResp, rbObj) = requestApiObject(
            path = API_FAVORITE,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf("aid" to aid),
            retryTimesOverride = 0,
        )
        val rbStatus = (rbObj["status"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val rbType = (rbObj["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val rbMsg = (rbObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val expectedRollback = if (actualType == "add") "remove" else "add"

        if (rbStatus != "ok" || rbType != expectedRollback) {
            throw JmResponseException(
                message = "收藏操作不符合预期（期望 [$expectedType]，实际为 [$actualType]），" +
                    "且自动回滚失败（期望 [$expectedRollback]，实际 status=[$rbStatus], type=[$rbType]）: $rbMsg",
                httpCode = rbResp.statusCode,
                url = rbResp.url,
            )
        }

        throw JmResponseException(
            message = "收藏操作不符合预期，期望 [$expectedType]，实际为 [$actualType]（已自动回滚还原收藏状态）: $msg",
            httpCode = resp.statusCode,
            url = resp.url,
        )
    }

    override suspend fun addFavoriteAlbum(
        albumId: String,
        folderId: String,
        rollbackWhenMismatch: Boolean,
    ) {
        toggleFavoriteAlbum(
            albumId = albumId,
            expectedType = "add",
            rollbackWhenMismatch = rollbackWhenMismatch,
        )
        if (folderId.isNotEmpty() && folderId != "0") {
            moveFavoriteAlbum(albumId, folderId)
        }
    }

    override suspend fun deleteFavoriteAlbum(
        albumId: String,
        folderId: String,
        rollbackWhenMismatch: Boolean,
    ) {
        toggleFavoriteAlbum(
            albumId = albumId,
            expectedType = "remove",
            rollbackWhenMismatch = rollbackWhenMismatch,
        )
    }

    override suspend fun createFavoriteFolder(folderName: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf("type" to "add", "folder_name" to folderName),
            retryTimesOverride = 0,
        )
    }

    override suspend fun renameFavoriteFolder(folderId: String, folderName: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf(
                "type" to "edit",
                "folder_id" to folderId,
                "folder_name" to folderName,
            )
        )
    }

    override suspend fun deleteFavoriteFolder(folderId: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf("type" to "del", "folder_id" to folderId)
        )
    }

    override suspend fun moveFavoriteAlbum(albumId: String, folderId: String, username: String) {
        editFavoriteFolder(
            formBody = mapOf(
                "type" to "move",
                "folder_id" to folderId,
                "aid" to JmTextParser.parseToJmId(albumId),
            )
        )
    }

    private suspend fun editFavoriteFolder(
        formBody: Map<String, String>,
        retryTimesOverride: Int? = null,
    ) {
        ensureInitialized()
        val (resp, dataObj) = requestApiObject(
            path = API_FAVORITE_FOLDER,
            method = JmHttpRequest.Method.POST,
            formBody = formBody,
            retryTimesOverride = retryTimesOverride,
        )
        requireStatusOk(resp, dataObj)
    }

    override suspend fun albumComments(
        jmId: String,
        page: Int,
        series: Int,
        withAdWcm: Int,
        needTotal: Boolean,
    ): JmCommentPage {
        ensureInitialized()
        val (_, dataObj) = requestApiObject(
            path = API_FORUM,
            queryParams = mapOf(
                "mode" to "all",
                "page" to page.toString(),
                "aid" to JmTextParser.parseToJmId(jmId),
            ),
        )
        return JmTextParser.parseApiCommentPage(dataObj, page)
    }

    override suspend fun forumComments(page: Int, withAdWcm: Int): JmCommentPage {
        ensureInitialized()
        val (_, dataObj) = requestApiObject(
            path = API_FORUM,
            queryParams = mapOf(
                "mode" to "all",
                "page" to page.toString(),
            ),
        )
        return JmTextParser.parseApiCommentPage(dataObj, page)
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
        form["comment"] = comment
        form["aid"] = aid
        if (commentId != null) {
            form["comment_id"] = commentId
        }
        val (resp, dataObj) = requestApiObject(
            path = API_COMMENT,
            method = JmHttpRequest.Method.POST,
            formBody = form,
            retryTimesOverride = 0,
        )
        requireStatusOk(resp, dataObj)
        return JmCommentSubmitResult(
            cid = (dataObj["cid"] as? JsonPrimitive)?.contentOrNull,
            message = (dataObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    override suspend fun getDaily(userId: String?, dailyId: String?): JmDailyInfo {
        ensureInitialized()
        val resolvedUid = userId ?: currentUserId
            ?: throw JmException("签到需要传入 userId 参数，或者先调用 login 方法")
        val (_, dataObj) = requestApiObject(
            path = API_DAILY,
            queryParams = mapOf("user_id" to resolvedUid),
        )
        return JmTextParser.parseApiDailyInfo(dataObj)
    }

    override suspend fun dailyCheckin(
        dailyId: String?,
        userId: String?,
        oldStep: Int,
    ): JmDailyCheckinResult {
        ensureInitialized()
        val resolvedUid = userId ?: currentUserId
            ?: throw JmException("签到需要传入 userId 参数，或者先调用 login 方法")
        val resolvedDailyId = dailyId ?: getDaily(resolvedUid).dailyId
            ?: throw JmResponseException("签到失败：签到信息缺少 daily_id")

        val (resp, dataObj) = requestApiObject(
            path = API_DAILY_CHK,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf(
                "user_id" to resolvedUid,
                "daily_id" to resolvedDailyId,
            ),
        )
        val msg = (dataObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val statusStr = (dataObj["status"] as? JsonPrimitive)?.contentOrNull
        val checkinStatus = when {
            JmConstants.DAILY_ALREADY_CHECKED_IN_KEYWORDS.any { it in msg } ->
                JmCheckinStatus.ALREADY_CHECKED_IN
            "Jcoin" in msg || "EXP" in msg || statusStr == "ok" || "成功" in msg ->
                JmCheckinStatus.SUCCESS
            else ->
                throw JmResponseException("签到失败：$msg", resp.statusCode, resp.url)
        }
        return JmDailyCheckinResult(status = checkinStatus, message = msg)
    }

    // ==================== Internal API Execution & Crypto ====================

    override fun validateResponseForRetry(
        response: JmHttpResponse,
        isImage: Boolean,
        ts: String?,
    ) {
        if (isImage) {
            requireImageSuccess(response)
            return
        }
        if (response.statusCode >= 500) {
            val msg = JmConstants.JM_ERROR_STATUS_CODE[response.statusCode]
                ?: "HTTP状态码: ${response.statusCode}"
            throw JmResponseException(
                message = "禁漫API异常响应, $msg",
                httpCode = response.statusCode,
                url = response.url,
                responseBody = response.bodyText,
            )
        }

        val urlPath = extractPath(response.url)
        if (urlPath == API_SCRAMBLE) return

        try {
            JmTextParser.tryParseJsonObject(response.bodyText)
        } catch (e: Exception) {
            throw JmResponseException(
                message = "请求不是 json 格式，强制重试！响应文本: [${JmTextParser.limitText(response.bodyText, 200)}]",
                httpCode = response.statusCode,
                url = response.url,
                responseBody = response.bodyText,
                cause = e,
            )
        }

        if (ts != null && urlPath == API_CHAPTER) {
            val outer = JmTextParser.tryParseJsonObject(response.bodyText)
            val code = (outer["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            val encoded = (outer["data"] as? JsonPrimitive)?.contentOrNull
            if (response.statusCode == 200 && code == 200 && !encoded.isNullOrEmpty()) {
                val chapterObj = runCatching {
                    JmTextParser.json.parseToJsonElement(JmCrypto.decodeRespData(encoded, ts)).jsonObject
                }.getOrNull()
                if (chapterObj != null && chapterObj.containsKey("name") &&
                    (chapterObj["images"] as? JsonArray).isNullOrEmpty()
                ) {
                    throw JmResponseException(
                        message = "章节返回数据不完整，强制重试！",
                        httpCode = response.statusCode,
                        url = response.url,
                    )
                }
            }
        }
    }

    override suspend fun fetchAlbumCoverBytes(albumId: String, size: String): ByteArray =
        fetchImageBytes(getAlbumCoverUrl(albumId, size))

    override suspend fun getHomePromote(): JmHomePage {
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_PROMOTE,
            queryParams = langParams(),
        )
        val sections = JmTextParser.parseApiPromoteSections(elem)
        return JmHomePage(sections = sections)
    }

    override suspend fun getPromoteList(promoteId: String, page: Int): JmPromoteListPage {
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_PROMOTE_LIST,
            queryParams = langParams(mapOf("id" to promoteId, "page" to page.toString())),
        )
        return JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_PROMOTE_LIST)
    }

    override suspend fun getLatestComics(page: Int): JmPromoteListPage {
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_LATEST,
            queryParams = langParams(mapOf("page" to page.toString())),
        )
        return JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_LATEST)
    }

    override suspend fun getSerialization(
        type: JmSerializationType,
        date: Int,
        page: Int,
    ): JmPromoteListPage {
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_SERIALIZATION,
            queryParams = langParams(
                mapOf(
                    "type" to type.value,
                    "date" to date.toString(),
                    "page" to page.toString(),
                )
            ),
        )
        return JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_PROMOTE_LIST)
    }

    override suspend fun getHotTags(): List<String> {
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_HOT_TAGS,
            queryParams = langParams(),
        )
        return JmTextParser.parseApiHotTags(elem)
    }

    override suspend fun likeAlbum(albumId: String): JmLikeResult {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val (_, dataObj) = requestApiObject(
            path = API_LIKE,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf("id" to aid),
            retryTimesOverride = 0,
        )
        return JmTextParser.parseApiLikeResult(dataObj)
    }

    private suspend fun requestApiElement(
        path: String,
        method: JmHttpRequest.Method = JmHttpRequest.Method.GET,
        queryParams: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        cookiesOverride: Map<String, String>? = null,
        retryTimesOverride: Int? = null,
    ): Pair<JmHttpResponse, JsonElement> {
        val executeOnce: suspend () -> Pair<JmHttpResponse, JsonElement> = {
            val (ts, headers) = buildHeadersAndTs(path)
            val resp = executeWithRetry(
                urlOrPath = path,
                method = method,
                headers = headers,
                queryParams = queryParams,
                formBody = formBody,
                cookiesOverride = cookiesOverride,
                ts = ts,
                retryTimesOverride = retryTimesOverride,
            )
            val decodedElem = decodeAndValidateApiResponse(resp, ts)
            resp to decodedElem
        }
        return if (path == API_LOGIN || path == API_SETTING) {
            executeOnce()
        } else {
            withSingleReauth(executeOnce)
        }
    }

    private suspend fun requestApiObject(
        path: String,
        method: JmHttpRequest.Method = JmHttpRequest.Method.GET,
        queryParams: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        cookiesOverride: Map<String, String>? = null,
        retryTimesOverride: Int? = null,
    ): Pair<JmHttpResponse, JsonObject> {
        val (resp, decodedElem) = requestApiElement(
            path = path,
            method = method,
            queryParams = queryParams,
            formBody = formBody,
            cookiesOverride = cookiesOverride,
            retryTimesOverride = retryTimesOverride,
        )
        val obj = decodedElem as? JsonObject
            ?: throw JmResponseException(
                message = "API 响应体不是 JSON 对象: $decodedElem",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        return resp to obj
    }

    private fun langParams(extra: Map<String, String> = emptyMap()): Map<String, String> =
        if (config.language.isBlank()) extra else extra + ("lang" to config.language)

    private fun decodeAndValidateApiResponse(resp: JmHttpResponse, ts: String): JsonElement {
        val outer = JmTextParser.tryParseJsonObject(resp.bodyText)
        val outerCode = (outer["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val encoded = (outer["data"] as? JsonPrimitive)?.contentOrNull

        if ((resp.statusCode == 401 || outerCode == 401) && !encoded.isNullOrEmpty()) {
            val decodedAuth = runCatching {
                JmTextParser.json.parseToJsonElement(JmCrypto.decodeRespData(encoded, ts)) as? JsonObject
            }.getOrNull()
            if (decodedAuth != null && (decodedAuth["type"] as? JsonPrimitive)?.contentOrNull == "auth_fail") {
                val errMsg = (outer["errorMsg"] as? JsonPrimitive)?.contentOrNull ?: "未登录或登录状态已失效"
                throw JmAuthExpiredException(
                    message = "未登录或登录状态已失效: $errMsg",
                    httpCode = resp.statusCode,
                    url = resp.url,
                )
            }
        }

        if (resp.statusCode != 200 || resp.bodyBytes.isEmpty() || outerCode != 200) {
            throw JmResponseException(
                message = "API 请求失败 (http=${resp.statusCode}, code=$outerCode): ${JmTextParser.limitText(resp.bodyText, 200)}",
                httpCode = resp.statusCode,
                url = resp.url,
                responseBody = resp.bodyText,
            )
        }

        if (encoded.isNullOrEmpty()) {
            throw JmResponseException(
                message = "响应数据为空: ${JmTextParser.limitText(resp.bodyText, 200)}",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }

        val plainJson = JmCrypto.decodeRespData(encoded, ts)
        return try {
            JmTextParser.json.parseToJsonElement(plainJson)
        } catch (e: Exception) {
            throw JmJsonException(
                message = "解密后 JSON 解析失败: ${e.message}",
                httpCode = resp.statusCode,
                url = resp.url,
                responseBody = plainJson,
                cause = e,
            )
        }
    }

    private fun buildHeadersAndTs(urlPath: String, includeAuth: Boolean = true): Pair<String, Map<String, String>> {
        val cleanPath = urlPath.substringBefore('?').trimEnd('/')
        val (tsLong, token, tokenParam) = when {
            cleanPath == API_SCRAMBLE -> {
                val ts = currentTimestampSeconds()
                val (t, tp) = JmCrypto.tokenAndTokenParam(ts, appVersion, JmConstants.APP_TOKEN_SECRET_2)
                Triple(ts, t, tp)
            }
            config.useFixedTimestamp && cleanPath != API_SETTING -> {
                cachedFixedAuth ?: run {
                    val ts = currentTimestampSeconds()
                    val (t, tp) = JmCrypto.tokenAndTokenParam(ts, appVersion, JmConstants.APP_TOKEN_SECRET)
                    Triple(ts, t, tp).also { cachedFixedAuth = it }
                }
            }
            else -> {
                val ts = currentTimestampSeconds()
                val (t, tp) = JmCrypto.tokenAndTokenParam(ts, appVersion, JmConstants.APP_TOKEN_SECRET)
                Triple(ts, t, tp)
            }
        }
        val headers = JmConstants.APP_HEADERS_TEMPLATE.toMutableMap()
        headers["token"] = token
        headers["tokenparam"] = tokenParam
        if (includeAuth) {
            jwtToken?.takeIf { it.isNotBlank() }?.let { headers["Authorization"] = "Bearer $it" }
        }
        return tsLong.toString() to headers
    }

    private fun requireStatusOk(resp: JmHttpResponse, dataObj: JsonObject) {
        val status = (dataObj["status"] as? JsonPrimitive)?.contentOrNull
        if (status != "ok") {
            val msg = (dataObj["msg"] as? JsonPrimitive)?.contentOrNull ?: dataObj.toString()
            throw JmResponseException(msg, resp.statusCode, resp.url)
        }
    }

    private fun extractPath(rawUrl: String): String = try {
        URI(rawUrl).path.orEmpty().trimEnd('/')
    } catch (_: Exception) {
        rawUrl.substringBefore('?').trimEnd('/')
    }

    companion object {
        const val API_SEARCH = "/search"
        const val API_CATEGORIES_FILTER = "/categories/filter"
        const val API_ALBUM = "/album"
        const val API_CHAPTER = "/chapter"
        const val API_SCRAMBLE = "/chapter_view_template"
        const val API_SETTING = "/setting"
        const val API_LOGIN = "/login"
        const val API_FAVORITE = "/favorite"
        const val API_FAVORITE_FOLDER = "/favorite_folder"
        const val API_FORUM = "/forum"
        const val API_COMMENT = "/comment"
        const val API_DAILY = "/daily"
        const val API_DAILY_CHK = "/daily_chk"
        const val API_PROMOTE = "/promote"
        const val API_PROMOTE_LIST = "/promote_list"
        const val API_LATEST = "/latest"
        const val API_SERIALIZATION = "/serialization"
        const val API_HOT_TAGS = "/hot_tags"
        const val API_LIKE = "/like"
    }
}
