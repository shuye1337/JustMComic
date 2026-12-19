package com.justmcomic.jm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
    private var skipInitialProbeFromSnapshot: Boolean = false

    fun getCurrentAppVersion(): String = appVersion

    fun setInitialAppVersion(version: String?) {
        if (!version.isNullOrBlank() && JmTextParser.compareVersions(version, appVersion) > 0) {
            appVersion = version
            cachedFixedAuth = null
        }
    }

    /**
     * Marks this client as warm-started from a valid persisted route snapshot so cold-start
     * user requests proceed immediately without blocking on domain discovery or probing.
     */
    fun markInitializedFromSnapshot() {
        skipInitialProbeFromSnapshot = true
    }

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
                    if (skipInitialProbeFromSnapshot && getDomainList().isNotEmpty()) {
                        initialized = true
                    } else {
                        if (config.autoUpdateDomain && config.customDomains.isEmpty()) {
                            val updated = fetchLatestApiDomains()
                            if (updated.isNotEmpty()) {
                                setDomainList(updated)
                            }
                        }
                        if (config.autoSelectBestRoute && getDomainList().size > 1) {
                            val best = probeApiDomainsInternal(waitForAll = false)
                            if (best != null) {
                                applySettingResponse(best.first, best.second)
                                settingAppliedFromProbe = true
                            }
                        }
                        initialized = true
                    }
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
        val best = probeApiDomainsInternal(waitForAll = true)
        if (best != null) {
            applySettingResponse(best.first, best.second)
        }
        probeImageDomainsInternal()
        initialized = true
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

    private sealed interface ProbeEvent {
        data class Result(val value: Triple<Long, JmHttpResponse, JsonObject>?) : ProbeEvent
        data object GraceTimeout : ProbeEvent
    }

    private suspend fun probeApiDomainsInternal(
        waitForAll: Boolean = false,
        graceWindowMs: Long = 250L,
    ): Pair<JmHttpResponse, JsonObject>? {
        val candidates = getDomainList()
        if (candidates.isEmpty()) return null
        val (ts, headers) = buildHeadersAndTs(API_SETTING, includeAuth = false)
        val results = coroutineScope {
            val channel = Channel<Triple<Long, JmHttpResponse, JsonObject>?>(Channel.UNLIMITED)
            val jobs = candidates.map { domain ->
                launch {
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
                                timeoutProfile = JmTimeoutProfile.PROBE,
                            )
                        )
                        val decoded = decodeAndValidateApiResponse(resp, ts) as? JsonObject
                            ?: throw JmResponseException("setting 响应不是 JSON 对象", resp.statusCode, resp.url)
                        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        val latencyMetric = resp.ttfbMs ?: elapsedMs
                        recordDomainResult(domain, latencyMetric, isImage = false, success = true)
                        channel.trySend(Triple(latencyMetric, resp, decoded))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        recordDomainResult(domain, latencyMs = null, isImage = false, success = false)
                        channel.trySend(null)
                    }
                }
            }

            val collected = ArrayList<Triple<Long, JmHttpResponse, JsonObject>>()
            var received = 0
            var graceTimerJob: Job? = null
            val graceExpired = CompletableDeferred<Unit>()
            try {
                while (received < jobs.size) {
                    val event = select<ProbeEvent> {
                        channel.onReceive { ProbeEvent.Result(it) }
                        if (graceTimerJob != null) {
                            graceExpired.onAwait { ProbeEvent.GraceTimeout }
                        }
                    }
                    when (event) {
                        is ProbeEvent.Result -> {
                            received++
                            val value = event.value
                            if (value != null) {
                                collected.add(value)
                                if (!waitForAll && graceTimerJob == null) {
                                    graceTimerJob = launch(Dispatchers.Default) {
                                        delay(graceWindowMs)
                                        graceExpired.complete(Unit)
                                    }
                                }
                            }
                        }
                        ProbeEvent.GraceTimeout -> break
                    }
                }
            } finally {
                graceTimerJob?.cancel()
                for (job in jobs) {
                    if (job.isActive) job.cancel()
                }
            }
            collected
        }
        reorderDomainsByHealth(isImage = false)
        return results.minByOrNull { it.first }?.let { it.second to it.third }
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
                                timeoutProfile = JmTimeoutProfile.PROBE,
                            )
                        )
                        if (resp.statusCode in 200..399) {
                            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                            val latencyMetric = resp.ttfbMs ?: elapsedMs
                            recordDomainResult(domain, latencyMetric, isImage = true, success = true)
                        } else {
                            recordDomainResult(domain, latencyMs = null, isImage = true, success = false)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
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
     * In [JmDispatchMode.BALANCED_HEDGED] mode, races all servers concurrently and cancels losers.
     */
    suspend fun fetchLatestApiDomains(): List<String> {
        val urls = JmConstants.API_URL_DOMAIN_SERVER_LIST.shuffled()
        if (config.dispatchMode != JmDispatchMode.BALANCED_HEDGED || urls.size <= 1) {
            for (serverUrl in urls) {
                val list = fetchDomainListFromServer(serverUrl)
                if (list.isNotEmpty()) return list
            }
            return emptyList()
        }

        return coroutineScope {
            val channel = Channel<List<String>>(Channel.UNLIMITED)
            val jobs = urls.map { serverUrl ->
                launch {
                    val list = fetchDomainListFromServer(serverUrl)
                    channel.trySend(list)
                }
            }
            try {
                repeat(jobs.size) {
                    val result = channel.receive()
                    if (result.isNotEmpty()) {
                        return@coroutineScope result
                    }
                }
                emptyList()
            } finally {
                for (job in jobs) {
                    if (job.isActive) job.cancel()
                }
            }
        }
    }

    private suspend fun fetchDomainListFromServer(serverUrl: String): List<String> = try {
        val resp = transport.execute(
            JmHttpRequest(
                url = serverUrl,
                timeoutProfile = JmTimeoutProfile.PROBE,
            )
        )
        val cleaned = resp.bodyText.dropWhile { it.code > 0x7F }
        if (cleaned.isBlank()) return emptyList()
        val decoded = JmCrypto.decodeRespData(cleaned, "", JmConstants.API_DOMAIN_SERVER_SECRET)
        val jsonObj = JmTextParser.tryParseJsonObject(decoded)
        (jsonObj["Server"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        emptyList()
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

    override suspend fun getAlbumDetail(
        albumId: String,
        allowRedirect: Boolean,
        forceRefresh: Boolean,
    ): JmAlbumDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(albumId)
        val album = cached("album:$id", tier = JmCacheTier.DETAIL, forceRefresh = forceRefresh) {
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
            return getAlbumDetail(album.seriesId, allowRedirect = false, forceRefresh = forceRefresh)
        }
        return album
    }

    override suspend fun getPhotoDetail(
        photoId: String,
        fetchAlbum: Boolean,
        fetchScrambleId: Boolean,
        forceRefresh: Boolean,
    ): JmPhotoDetail {
        ensureInitialized()
        val id = JmTextParser.parseToJmId(photoId)
        val cachedScramble = if (fetchScrambleId && !forceRefresh) scrambleCache[id] else null

        val (basePhoto, prefetchedScramble) = if (fetchScrambleId && cachedScramble == null) {
            coroutineScope {
                val photoDeferred = async { loadBasePhoto(id, forceRefresh) }
                val scrambleDeferred = async { getScrambleId(id, forceRefresh = forceRefresh) }
                photoDeferred.await() to scrambleDeferred.await()
            }
        } else {
            loadBasePhoto(id, forceRefresh) to cachedScramble
        }

        if (prefetchedScramble != null) {
            scrambleCache[basePhoto.photoId] = prefetchedScramble
            scrambleCache[basePhoto.albumId] = prefetchedScramble
        }

        if (!fetchAlbum) {
            return if (fetchScrambleId) {
                basePhoto.copy(scrambleId = prefetchedScramble ?: getScrambleId(basePhoto.photoId, basePhoto.albumId, forceRefresh))
            } else {
                basePhoto
            }
        }

        return coroutineScope {
            val albumDeferred = async { getAlbumDetail(basePhoto.albumId, forceRefresh = forceRefresh) }
            val resolvedScramble = if (fetchScrambleId) {
                prefetchedScramble ?: async { getScrambleId(basePhoto.photoId, basePhoto.albumId, forceRefresh) }.await()
            } else {
                basePhoto.scrambleId
            }
            basePhoto.copy(
                fromAlbum = albumDeferred.await(),
                scrambleId = resolvedScramble,
            )
        }
    }

    private suspend fun loadBasePhoto(id: String, forceRefresh: Boolean): JmPhotoDetail =
        cached("photo:$id", tier = JmCacheTier.DETAIL, forceRefresh = forceRefresh) {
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
            val imageDomain = getImageDomainList().firstOrNull()
                ?: JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.first()
            JmTextParser.parseApiPhoto(dataObj, imageDomain)
        }

    suspend fun getScrambleId(
        photoId: String,
        albumId: String? = null,
        forceRefresh: Boolean = false,
    ): String {
        if (!forceRefresh) {
            scrambleCache[photoId]?.let { return it }
            if (albumId != null) {
                scrambleCache[albumId]?.let { return it }
            }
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
        year: Int?,
        month: Int?,
        forceRefresh: Boolean,
    ): JmSearchPage {
        ensureInitialized()
        val cacheKey = "search:$searchQuery:$page:${target.mainTag}:${orderBy.value}:${time.value}:$year:$month"
        return cached(cacheKey, tier = JmCacheTier.SEARCH, forceRefresh = forceRefresh) {
            val query = buildMap {
                put("main_tag", target.mainTag.toString())
                put("search_query", searchQuery)
                put("page", page.toString())
                put("o", orderBy.value)
                put("t", time.value)
                if (year != null) {
                    put("y", year.toString())
                    if (month != null) put("m", month.toString())
                }
            }
            val (_, dataObj) = requestApiObject(
                path = API_SEARCH,
                queryParams = query,
            )
            val redirectAid = (dataObj["redirect_aid"] as? JsonPrimitive)?.contentOrNull
            if (!redirectAid.isNullOrBlank()) {
                return@cached JmSearchPage.wrapSingleAlbum(getAlbumDetail(redirectAid, forceRefresh = forceRefresh), page)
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
        forceRefresh: Boolean,
    ): JmCategoryPage {
        ensureInitialized()
        val o = if (time != JmTimeRange.ALL) "${orderBy.value}_${time.value}" else orderBy.value
        val effectiveCategory = if (!subCategory.isNullOrBlank() && category != JmCategory.ALL) {
            "${category.value}_${subCategory}"
        } else {
            category.value
        }
        val cacheKey = "categories:$page:$effectiveCategory:$o"
        return cached(cacheKey, tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, dataObj) = requestApiObject(
                path = API_CATEGORIES_FILTER,
                queryParams = mapOf(
                    "page" to page.toString(),
                    "order" to "",
                    "c" to effectiveCategory,
                    "o" to o,
                ),
            )
            JmTextParser.parseApiSearchPage(dataObj, page)
        }
    }

    override suspend fun getWeek(forceRefresh: Boolean): JmWeekInfo {
        ensureInitialized()
        return cached("week_info", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, dataObj) = requestApiObject(path = API_WEEK)
            JmTextParser.parseApiWeekInfo(dataObj)
        }
    }

    override suspend fun weekFilter(
        categoryId: String?,
        weekType: String,
        page: Int,
        forceRefresh: Boolean,
    ): JmWeekPage {
        require(page >= 1) { "页码必须大于等于 1: $page" }
        ensureInitialized()
        val cacheKey = "week_filter:${categoryId.orEmpty()}:$weekType:$page"
        return cached(cacheKey, tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, dataObj) = requestApiObject(
                path = API_WEEK_FILTER,
                queryParams = mapOf(
                    "id" to categoryId.orEmpty(),
                    "type" to weekType,
                    "page" to page.toString(),
                ),
            )
            JmTextParser.parseApiWeekPage(dataObj, page)
        }
    }

    override suspend fun albumTracking(
        page: Int,
        username: String,
    ): JmTrackingPage {
        require(page >= 1) { "页码必须大于等于 1: $page" }
        ensureInitialized()
        val (_, elem) = requestApiElement(
            path = API_ALBUM_TRACKING,
            method = JmHttpRequest.Method.POST,
            formBody = mapOf("page" to page.toString()),
        )
        return JmTextParser.parseApiTrackingPage(elem, page)
    }

    override suspend fun isAlbumTracked(albumId: String): Boolean {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        val (_, elem) = requestApiElement(
            path = API_ALBUM_SERTRACKING,
            queryParams = mapOf("id" to aid),
        )
        return when (elem) {
            is JsonPrimitive -> elem.booleanOrNull
                ?: elem.contentOrNull?.let { it == "true" || it == "1" }
                ?: false
            is JsonObject -> (elem["is_tracking"] as? JsonPrimitive)?.booleanOrNull
                ?: (elem["tracking"] as? JsonPrimitive)?.booleanOrNull
                ?: false
            else -> false
        }
    }

    override suspend fun toggleAlbumTracking(albumId: String): Boolean {
        ensureInitialized()
        val aid = JmTextParser.parseToJmId(albumId)
        requestApiAction(
            path = API_ALBUM_SERTRACKING,
            formBody = mapOf("id" to aid),
        )
        return true
    }

    override suspend fun getUserProfile(
        userId: String?,
        username: String,
    ): JmUserProfile {
        ensureInitialized()
        val resolvedUid = userId?.takeIf { it.isNotBlank() } ?: currentUserId
            ?: throw JmException("读取用户资料需要传入 userId 参数，或者先登录账号")
        val (_, dataObj) = requestApiObject(path = "$API_USEREDIT/$resolvedUid")
        return JmTextParser.parseApiUserProfile(dataObj)
    }

    override suspend fun deleteComment(
        commentId: String,
        albumId: String?,
    ): Boolean {
        ensureInitialized()
        val form = buildMap {
            put("comment_id", commentId)
            if (!albumId.isNullOrBlank()) {
                put("aid", JmTextParser.parseToJmId(albumId))
            }
        }
        requestApiAction(
            path = API_COMMENT_DELETE,
            formBody = form,
        )
        return true
    }

    override suspend fun getFavoriteTags(): List<String> {
        ensureInitialized()
        val (_, elem) = requestApiElement(path = API_TAGS_FAVORITE)
        return JmTextParser.parseApiFavoriteTags(elem)
    }

    override suspend fun updateFavoriteTags(
        tags: List<String>,
        remove: Boolean,
    ): Boolean {
        val normalized = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(normalized.isNotEmpty()) { "tags 不能为空" }
        ensureInitialized()
        requestApiAction(
            path = API_TAGS_FAVORITE_UPDATE,
            formBody = mapOf(
                "type" to if (remove) "remove" else "add",
                "tags" to normalized.joinToString(","),
            ),
        )
        return true
    }

    override suspend fun getNovelDetail(novelId: String): JmNovelDetail {
        ensureInitialized()
        val nid = JmTextParser.parseToJmId(novelId)
        val (_, dataObj) = requestApiObject(
            path = API_NOVEL,
            queryParams = langParams(mapOf("nid" to nid)),
        )
        return JmTextParser.parseApiNovelDetail(dataObj)
    }

    override suspend fun getNovelChapter(
        ncid: String,
        lang: String?,
    ): JmNovelChapterContent {
        ensureInitialized()
        val effectiveLang = (lang?.takeIf { it.isNotBlank() } ?: config.language).lowercase()
        val (_, dataObj) = requestApiObject(
            path = API_NOVEL_CHAPTERS,
            queryParams = mapOf(
                "ncid" to ncid,
                "lang" to effectiveLang,
            ),
        )
        return JmTextParser.parseApiNovelChapter(ncid, dataObj)
    }

    override suspend fun getNovels(
        orderBy: JmOrderBy,
        time: JmTimeRange,
        forceRefresh: Boolean,
    ): JmNovelPage {
        ensureInitialized()
        val cacheKey = "novels:${orderBy.value}:${time.value}"
        return cached(cacheKey, tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_NOVEL_LIST,
                queryParams = mapOf(
                    "o" to orderBy.value,
                    "t" to time.value,
                ),
            )
            JmTextParser.parseApiNovelPage(elem, pageNumber = 1)
        }
    }

    override suspend fun searchNovels(
        searchQuery: String,
        forceRefresh: Boolean,
    ): JmNovelPage {
        ensureInitialized()
        val cacheKey = "search_novels:$searchQuery"
        return cached(cacheKey, tier = JmCacheTier.SEARCH, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_NOVEL_SEARCH,
                queryParams = mapOf(
                    "search_query" to searchQuery,
                ),
            )
            JmTextParser.parseApiNovelPage(elem, pageNumber = 1)
        }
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
        date: String?,
    ): JmDailyCheckinResult {
        ensureInitialized()
        val resolvedUid = userId ?: currentUserId
            ?: throw JmException("签到需要传入 userId 参数，或者先调用 login 方法")
        val resolvedDailyId = dailyId ?: getDaily(resolvedUid).dailyId
            ?: throw JmResponseException("签到失败：签到信息缺少 daily_id")
        val form = buildMap {
            put("user_id", resolvedUid)
            put("daily_id", resolvedDailyId)
            if (!date.isNullOrBlank()) put("date", date)
        }

        val (resp, dataObj) = requestApiObject(
            path = API_DAILY_CHK,
            method = JmHttpRequest.Method.POST,
            formBody = form,
            retryTimesOverride = 0,
        )
        val msg = (dataObj["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val statusStr = (dataObj["status"] as? JsonPrimitive)?.contentOrNull
        val checkinStatus = when {
            JmConstants.DAILY_ALREADY_CHECKED_IN_KEYWORDS.any { it in msg } ->
                JmCheckinStatus.ALREADY_CHECKED_IN
            statusStr == "ok" || JmConstants.API_DAILY_SUCCESS_KEYWORDS.any { it in msg } ->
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

    override suspend fun getHomePromote(forceRefresh: Boolean): JmHomePage {
        ensureInitialized()
        return cached("home_promote:${config.language}", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_PROMOTE,
                queryParams = langParams(),
            )
            val sections = JmTextParser.parseApiPromoteSections(elem)
            JmHomePage(sections = sections)
        }
    }

    override suspend fun getPromoteList(
        promoteId: String,
        page: Int,
        forceRefresh: Boolean,
    ): JmPromoteListPage {
        ensureInitialized()
        return cached("promote_list:$promoteId:$page:${config.language}", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_PROMOTE_LIST,
                queryParams = langParams(mapOf("id" to promoteId, "page" to page.toString())),
            )
            JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_PROMOTE_LIST)
        }
    }

    override suspend fun getLatestComics(page: Int, forceRefresh: Boolean): JmPromoteListPage {
        ensureInitialized()
        return cached("latest:$page:${config.language}", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_LATEST,
                queryParams = langParams(mapOf("page" to page.toString())),
            )
            JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_LATEST)
        }
    }

    override suspend fun getSerialization(
        type: JmSerializationType,
        date: Int,
        page: Int,
        forceRefresh: Boolean,
    ): JmPromoteListPage {
        ensureInitialized()
        return cached("serialization:${type.value}:$date:$page:${config.language}", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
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
            JmTextParser.parseApiPromoteListPage(elem, page, JmConstants.PAGE_SIZE_PROMOTE_LIST)
        }
    }

    override suspend fun getHotTags(forceRefresh: Boolean): List<String> {
        ensureInitialized()
        return cached("hot_tags:${config.language}", tier = JmCacheTier.LIST, forceRefresh = forceRefresh) {
            val (_, elem) = requestApiElement(
                path = API_HOT_TAGS,
                queryParams = langParams(),
            )
            JmTextParser.parseApiHotTags(elem)
        }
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

    private data class ParsedApiPayload(
        val outer: JsonObject,
        val decodedElem: JsonElement?,
    )

    private suspend fun requestApiElement(
        path: String,
        method: JmHttpRequest.Method = JmHttpRequest.Method.GET,
        queryParams: Map<String, String> = emptyMap(),
        formBody: Map<String, String> = emptyMap(),
        cookiesOverride: Map<String, String>? = null,
        retryTimesOverride: Int? = null,
        allowEmptyData: Boolean = false,
    ): Pair<JmHttpResponse, JsonElement> {
        val executeOnce: suspend () -> Pair<JmHttpResponse, JsonElement> = {
            val (ts, headers) = buildHeadersAndTs(path)
            val (resp, payload) = executeWithRetryDecoded(
                urlOrPath = path,
                method = method,
                headers = headers,
                queryParams = queryParams,
                formBody = formBody,
                cookiesOverride = cookiesOverride,
                ts = ts,
                retryTimesOverride = retryTimesOverride,
                timeoutProfile = JmTimeoutProfile.API,
                decoder = { httpResp ->
                    if (httpResp.statusCode >= 500) {
                        val msg = JmConstants.JM_ERROR_STATUS_CODE[httpResp.statusCode]
                            ?: "HTTP状态码: ${httpResp.statusCode}"
                        throw JmResponseException(
                            message = "禁漫API异常响应, $msg",
                            httpCode = httpResp.statusCode,
                            url = httpResp.url,
                            responseBody = httpResp.bodyText,
                        )
                    }
                    // Parse and decrypt once; only retry on non-JSON, 5xx, or incomplete chapter payloads.
                    val outer = try {
                        JmTextParser.tryParseJsonObject(httpResp.bodyText)
                    } catch (e: Exception) {
                        throw JmResponseException(
                            message = "请求不是 json 格式，强制重试！响应文本: [${JmTextParser.limitText(httpResp.bodyText, 200)}]",
                            httpCode = httpResp.statusCode,
                            url = httpResp.url,
                            responseBody = httpResp.bodyText,
                            cause = e,
                        )
                    }
                    val outerCode = (outer["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    val encoded = (outer["data"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                    val decodedElem = if (!encoded.isNullOrEmpty()) {
                        val plain = runCatching { JmCrypto.decodeRespData(encoded, ts) }.getOrNull()
                        if (plain != null) {
                            runCatching { JmTextParser.json.parseToJsonElement(plain) }.getOrNull()
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                    if (path == API_CHAPTER && httpResp.statusCode == 200 && outerCode == 200 &&
                        decodedElem is JsonObject &&
                        decodedElem.containsKey("name") &&
                        (decodedElem["images"] as? JsonArray).isNullOrEmpty()
                    ) {
                        throw JmResponseException(
                            message = "章节返回数据不完整，强制重试！",
                            httpCode = httpResp.statusCode,
                            url = httpResp.url,
                        )
                    }
                    ParsedApiPayload(outer = outer, decodedElem = decodedElem)
                },
            )
            // Validate 4xx / auth_fail / business status outside the retry loop so non-retryable responses never loop.
            val finalElem = finalizeApiResponse(resp, payload.outer, payload.decodedElem, ts, allowEmptyData)
            resp to finalElem
        }
        return if (path == API_LOGIN || path == API_SETTING) {
            executeOnce()
        } else {
            withSingleReauth(executeOnce)
        }
    }

    private suspend fun requestApiAction(
        path: String,
        formBody: Map<String, String> = emptyMap(),
    ): JsonElement {
        val (resp, elem) = requestApiElement(
            path = path,
            method = JmHttpRequest.Method.POST,
            formBody = formBody,
            retryTimesOverride = 0,
            allowEmptyData = true,
        )
        if (elem is JsonObject && elem.isNotEmpty()) {
            val status = (elem["status"] as? JsonPrimitive)?.contentOrNull
            val code = (elem["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            val error = (elem["error"] as? JsonPrimitive)?.contentOrNull
            if (!error.isNullOrBlank() ||
                (status != null && status.lowercase() !in setOf("ok", "success", "1")) ||
                (code != null && code != 200)
            ) {
                val msg = (elem["msg"] as? JsonPrimitive)?.contentOrNull ?: error ?: elem.toString()
                throw JmResponseException(msg, resp.statusCode, resp.url)
            }
        }
        return elem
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

    private fun decodeAndValidateApiResponse(
        resp: JmHttpResponse,
        ts: String,
        allowEmptyData: Boolean = false,
    ): JsonElement {
        val outer = JmTextParser.tryParseJsonObject(resp.bodyText)
        val encoded = (outer["data"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        val decodedElem = if (!encoded.isNullOrEmpty()) {
            val plain = runCatching { JmCrypto.decodeRespData(encoded, ts) }.getOrNull()
            if (plain != null) {
                runCatching { JmTextParser.json.parseToJsonElement(plain) }.getOrNull()
            } else {
                null
            }
        } else {
            null
        }
        return finalizeApiResponse(resp, outer, decodedElem, ts, allowEmptyData)
    }

    private fun finalizeApiResponse(
        resp: JmHttpResponse,
        outer: JsonObject,
        decodedElem: JsonElement?,
        ts: String,
        allowEmptyData: Boolean = false,
    ): JsonElement {
        val outerCode = (outer["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val dataElem = outer["data"]
        val encoded = (dataElem as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        val errorMsg = (outer["errorMsg"] as? JsonPrimitive)?.contentOrNull.orEmpty()

        // Plain 401 auth failure without encrypted payload (e.g. data: [] & errorMsg: "Authentication fail.")
        if (errorMsg == "Authentication fail." && dataElem is kotlinx.serialization.json.JsonArray && dataElem.isEmpty()) {
            throw JmAuthExpiredException(
                message = "未登录或登录状态已失效: $errorMsg",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }

        // Check encrypted payload for auth_fail / auth keywords even before outer status checks
        if (decodedElem is JsonObject) {
            val typeStr = (decodedElem["type"] as? JsonPrimitive)?.contentOrNull
            val statusStr = (decodedElem["status"] as? JsonPrimitive)?.contentOrNull
            val msgStr = (decodedElem["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (typeStr == "auth_fail" ||
                (statusStr.equals("fail", ignoreCase = true) &&
                    JmConstants.API_AUTH_REQUIRED_KEYWORDS.any { it in msgStr })
            ) {
                val detail = msgStr.ifEmpty { errorMsg }.ifEmpty { "未登录或登录状态已失效" }
                throw JmAuthExpiredException(
                    message = "未登录或登录状态已失效: $detail",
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

        // Non-string primitives (e.g. boolean from /album_sertracking) or empty data when allowed
        if (dataElem is JsonPrimitive && !dataElem.isString) {
            return dataElem
        }
        if (encoded.isNullOrEmpty()) {
            if (allowEmptyData) {
                return JsonObject(emptyMap())
            }
            throw JmResponseException(
                message = "响应数据为空: ${JmTextParser.limitText(resp.bodyText, 200)}",
                httpCode = resp.statusCode,
                url = resp.url,
            )
        }

        if (decodedElem != null) {
            return decodedElem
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
        const val API_WEEK = "/week"
        const val API_WEEK_FILTER = "/week/filter"
        const val API_ALBUM_TRACKING = "/album_tracking"
        const val API_ALBUM_SERTRACKING = "/album_sertracking"
        const val API_USEREDIT = "/useredit"
        const val API_COMMENT_DELETE = "/comment_delete"
        const val API_TAGS_FAVORITE = "/tags_favorite"
        const val API_TAGS_FAVORITE_UPDATE = "/tags_favorite_update"
        const val API_NOVEL = "/novel"
        const val API_NOVEL_CHAPTERS = "/novelchapters"
        const val API_NOVEL_LIST = "/novels"
        const val API_NOVEL_SEARCH = "/search_novels"
    }
}
