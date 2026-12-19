package com.justmcomic.jm

import java.net.Proxy

/**
 * Search and category sort orders supported by JMComic.
 */
enum class JmOrderBy(val value: String) {
    LATEST("mr"),
    /** Mobile API only. */
    OLD("old"),
    VIEW("mv"),
    PICTURE("mp"),
    LIKE("tf"),

    /** HTML client only. */
    SCORE("tr"),

    /** HTML client only. */
    COMMENT("md"),
}

/**
 * Favorite folder sort orders.
 */
enum class JmFavoriteOrderBy(val value: String) {
    FAVORITE_TIME("mr"),
    UPDATE_TIME("mp"),
}

/**
 * Time range filters for search and ranking.
 */
enum class JmTimeRange(val value: String) {
    TODAY("t"),
    WEEK("w"),
    MONTH("m"),
    ALL("a"),
}

/**
 * Primary comic categories.
 */
enum class JmCategory(val value: String) {
    ALL("0"),
    DOUJIN("doujin"),
    SINGLE("single"),
    SHORT("short"),
    ANOTHER("another"),
    HANMAN("hanman"),
    MEIMAN("meiman"),
    ANOTHER_COSPLAY("another_cosplay"),
    DOUJIN_COSPLAY("doujin_cosplay"),
    THREE_D("3D"),
    ENGLISH_SITE("english_site"),
}

/**
 * Secondary categories (HTML routes by `/albums/{cat}_sub_{sub}`; mobile API concatenates `{cat}_{sub}`).
 */
object JmSubCategory {
    const val CHINESE = "chinese"
    const val JAPANESE = "japanese"
    const val NO_MOSAIC = "no_mosaic"
    const val COLORING = "coloring"
    const val ANOTHER_OTHER = "other"
    const val ANOTHER_3D = "3d"
    const val ANOTHER_COSPLAY = "cosplay"
    const val DOUJIN_CG = "CG"
    const val SINGLE_YOUTH = "youth"
    const val MEIMAN_18SCAN = "18scan"
    const val MEIMAN_MANHWA = "manhwa"
    const val MEIMAN_COMIC = "comic"
    const val MEIMAN_OTHER = "other"
    const val MEIMAN_IRODORI = "irodori"
    const val MEIMAN_FAKKU = "fakku"
}

/**
 * Filter types for `/week` weekly must-see recommendations.
 */
enum class JmWeekType(val value: String) {
    MANGA("manga"),
    ANOTHER("another"),
}

/**
 * Search target field (`main_tag` parameter).
 */
enum class JmSearchTarget(val mainTag: Int) {
    SITE(0),
    WORK(1),
    AUTHOR(2),
    TAG(3),
    ACTOR(4),
}

/**
 * Filter types for `/serialization` weekly update list.
 */
enum class JmSerializationType(val value: String) {
    ALL("all"),
    MANGA("manga"),
    HANMAN("hanman"),
}

/**
 * Timeout profiles matched to request type so dead probes fail fast while large images never stall prematurely.
 */
enum class JmTimeoutProfile {
    PROBE,
    API,
    IMAGE,
}

/**
 * Request dispatch strategy across candidate domains.
 */
enum class JmDispatchMode {
    /** Probe racing plus staggered backup hedging on slow idempotent GET requests. */
    BALANCED_HEDGED,

    /** Original sequential failover without speculative hedging requests. */
    LEGACY_SEQUENTIAL,
}

/**
 * Protocol, crypto, and fallback domain constants aligned with JMComic-Crawler-Python 2.7.15.
 */
object JmConstants {
    const val PROTOCOL_HTTPS = "https://"
    const val JM_REDIRECT_URL = "${PROTOCOL_HTTPS}jm365.work/3YeBdF"
    const val JM_PUB_URL = "${PROTOCOL_HTTPS}jmcomicgo.org"

    const val PAGE_SIZE_SEARCH = 80
    const val PAGE_SIZE_PROMOTE_LIST = 30
    const val PAGE_SIZE_LATEST = 30
    const val PAGE_SIZE_FAVORITE = 20
    const val PAGE_SIZE_WEEK = 20
    const val PAGE_SIZE_TRACKING = 20
    const val PAGE_SIZE_SERIALIZATION = 40
    const val PAGE_SIZE_COMMENT = 10

    const val SCRAMBLE_220980 = 220980
    const val SCRAMBLE_268850 = 268850
    const val SCRAMBLE_421926 = 421926

    const val DEFAULT_AUTHOR = "default_author"

    const val APP_TOKEN_SECRET = "185Hcomic3PAPP7R"
    const val APP_TOKEN_SECRET_2 = "18comicAPPContent"
    const val APP_DATA_SECRET = "185Hcomic3PAPP7R"
    const val API_DOMAIN_SERVER_SECRET = "diosfjckwpqpdfjkvnqQjsik"
    const val DEFAULT_APP_VERSION = "2.1.15"

    val DEFAULT_DOMAIN_IMAGE_LIST: List<String> = listOf(
        "cdn-msp.jmdanjonproxy.vip",
        "cdn-msp2.jmdanjonproxy.vip",
        "cdn-msp.jmdanjonproxy.xyz",
        "cdn-msp12.jmdanjonproxy.xyz",
        "cdn-msp.jmapiproxy3.cc",
        "cdn-msp2.jmapiproxy3.cc",
        "cdn-msp.jmapiproxy1.cc",
        "cdn-msp.jmapiproxy2.cc",
    )

    val DEFAULT_DOMAIN_API_LIST: List<String> = listOf(
        "www.cdnutc.club",
        "www.cdnutc.cc",
        "www.cdngwc.net",
        "www.cdngwc.club",
        "www.cdnutc.me",
    )

    val API_URL_DOMAIN_SERVER_LIST: List<String> = listOf(
        "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
        "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
        "https://rup4a04-c03.tos-cn-beijing.bytepluses.com.cn/newsvr-2025.txt",
    )

    val APP_HEADERS_TEMPLATE: Map<String, String> = mapOf(
        "Accept-Encoding" to "gzip, deflate",
        "user-agent" to "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Safari/537.36",
    )

    val APP_HEADERS_IMAGE: Map<String, String> = mapOf(
        "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        "X-Requested-With" to "com.JMComic3.app",
        "Accept-Language" to "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7",
    )

    val HTML_HEADERS_TEMPLATE: Map<String, String> = mapOf(
        "accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8," +
            "application/signed-exchange;v=b3;q=0.7",
        "accept-language" to "zh-CN,zh;q=0.9",
        "cache-control" to "no-cache",
        "dnt" to "1",
        "pragma" to "no-cache",
        "priority" to "u=0, i",
        "referer" to "https://18comic.vip/",
        "sec-ch-ua" to "\"Chromium\";v=\"124\", \"Google Chrome\";v=\"124\", \"Not-A.Brand\";v=\"99\"",
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Windows\"",
        "sec-fetch-dest" to "document",
        "sec-fetch-mode" to "navigate",
        "sec-fetch-site" to "none",
        "sec-fetch-user" to "?1",
        "upgrade-insecure-requests" to "1",
        "user-agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Safari/537.36",
    )

    val JM_ERROR_RESPONSE_TEXT: Map<String, String> = mapOf(
        "Could not connect to mysql! Please check your database settings!" to "禁漫服务器内部报错",
        "Restricted Access!" to "禁漫拒绝你所在ip地区的访问，你可以选择: 换域名/换代理",
    )

    val JM_ERROR_STATUS_CODE: Map<Int, String> = mapOf(
        403 to "ip地区禁止访问/爬虫被识别",
        500 to "500: 禁漫服务器内部异常（可能是服务器过载，可以切换ip或稍后重试）",
        520 to "520: Web server is returning an unknown error (禁漫服务器内部报错)",
        524 to "524: The origin web server timed out responding to this request. (禁漫服务器处理超时)",
    )

    val DAILY_ALREADY_CHECKED_IN_KEYWORDS: List<String> = listOf(
        "今天已經簽到過了",
        "今天已经签到过了",
        "已完成打卡",
        "今天已经签到",
        "今日已完成",
        "已簽到",
        "簽到過",
        "已完成",
        "已签到",
        "签到过",
        "已经签到",
        "已打卡",
    )

    val API_DAILY_SUCCESS_KEYWORDS: List<String> = listOf(
        "Jcoin",
        "EXP",
        "成功",
        "補簽成功",
        "补签成功",
    )

    val API_AUTH_REQUIRED_KEYWORDS: List<String> = listOf(
        "請先登入",
        "请先登入",
        "请先登录",
        "尚未登入",
        "尚未登录",
    )

    val USER_PROFILE_EXCLUDED_KEYS: Set<String> = setOf("password", "password_confirm")

    fun newHtmlHeaders(domain: String = "18comic.vip"): Map<String, String> {
        val headers = HTML_HEADERS_TEMPLATE.toMutableMap()
        headers["authority"] = domain
        headers["origin"] = "$PROTOCOL_HTTPS$domain"
        headers["referer"] = "$PROTOCOL_HTTPS$domain"
        return headers
    }

    fun newHtmlImageHeaders(refererDomain: String = "18comic.vip"): Map<String, String> = mapOf(
        "accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
        "accept-language" to "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7",
        "referer" to "$PROTOCOL_HTTPS$refererDomain/",
        "sec-ch-ua" to "\"Chromium\";v=\"124\", \"Google Chrome\";v=\"124\", \"Not-A.Brand\";v=\"99\"",
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Windows\"",
        "sec-fetch-dest" to "image",
        "sec-fetch-mode" to "no-cors",
        "sec-fetch-site" to "cross-site",
        "user-agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Safari/537.36",
    )
}

/**
 * Configuration options for [JmApiClient] and [JmHtmlClient].
 */
data class JmClientConfig(
    val retryTimes: Int = 5,
    val timeoutSeconds: Long = 30L,
    val connectTimeoutSeconds: Long = 8L,
    val probeTimeoutSeconds: Long = 5L,
    val apiReadTimeoutSeconds: Long = 15L,
    val imageReadTimeoutSeconds: Long = 25L,
    val dispatchMode: JmDispatchMode = JmDispatchMode.LEGACY_SEQUENTIAL,
    val hedgeApiDelayMs: Long = 1500L,
    val hedgeImageDelayMs: Long = 3000L,
    val maxHedgesPerRequest: Int = 1,
    val imageTopK: Int = 3,
    val cacheMaxEntries: Int = 200,
    val enableCache: Boolean = false,
    val useFixedTimestamp: Boolean = true,
    val autoUpdateDomain: Boolean = true,
    val autoSelectBestRoute: Boolean = false,
    val requireCookies: Boolean = true,
    val useNewerAppVersion: Boolean = true,
    val customDomains: List<String> = emptyList(),
    val customImageDomains: List<String> = emptyList(),
    val initialCookies: Map<String, String> = emptyMap(),
    val initialJwtToken: String? = null,
    val initialUsername: String? = null,
    val initialUserId: String? = null,
    val proxy: Proxy? = null,
    val language: String = "TW",
) {
    init {
        require(retryTimes >= 0) { "retryTimes must be >= 0, got $retryTimes" }
        require(timeoutSeconds > 0) { "timeoutSeconds must be > 0, got $timeoutSeconds" }
        require(connectTimeoutSeconds > 0) { "connectTimeoutSeconds must be > 0, got $connectTimeoutSeconds" }
        require(probeTimeoutSeconds > 0) { "probeTimeoutSeconds must be > 0, got $probeTimeoutSeconds" }
        require(apiReadTimeoutSeconds > 0) { "apiReadTimeoutSeconds must be > 0, got $apiReadTimeoutSeconds" }
        require(imageReadTimeoutSeconds > 0) { "imageReadTimeoutSeconds must be > 0, got $imageReadTimeoutSeconds" }
        require(hedgeApiDelayMs >= 0) { "hedgeApiDelayMs must be >= 0, got $hedgeApiDelayMs" }
        require(hedgeImageDelayMs >= 0) { "hedgeImageDelayMs must be >= 0, got $hedgeImageDelayMs" }
        require(maxHedgesPerRequest >= 0) { "maxHedgesPerRequest must be >= 0, got $maxHedgesPerRequest" }
        require(imageTopK >= 1) { "imageTopK must be >= 1, got $imageTopK" }
        require(cacheMaxEntries >= 1) { "cacheMaxEntries must be >= 1, got $cacheMaxEntries" }
    }
}
