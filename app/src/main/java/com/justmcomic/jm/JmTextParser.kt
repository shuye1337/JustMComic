package com.justmcomic.jm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.io.encoding.Base64

/**
 * URL, JSON, and HTML parsing helpers ported from `JmcomicText`, `JmPageTool`,
 * `JmApiAdaptTool`, `HtmlTextParser`, and `CommentParser`.
 */
object JmTextParser {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val patternJmDomain = Regex("""https?://([\w.-]+)""")
    private val patternJmMediaUrl = Regex("""^https?://([^/]+)(/media/.*)$""")
    private val patternJmPaId1 = Regex("""(photos?|albums?)/(\d+)""")
    private val patternJmPaId2 = Regex("""id=(\d+)""")
    private val patternHtmlPubDomain = Regex("""[\w-]+\.\w+/?\w+""")
    private val patternApiJsonObject = Regex("""\{[\s\S]*?\}""")

    // HTML photo patterns
    private val patternPhotoId = Regex("""<meta property="og:url" content=".*?/photo/(\d+)/?.*?">""")
    private val patternPhotoScrambleId = Regex("""var scramble_id = (\d+);""")
    private val patternPhotoName = Regex("""<title>([\s\S]*?)\|.*</title>""")
    private val patternPhotoDomain = Regex("""src="https://(.*?)/media/albums/blank""")
    private val patternPhotoDataOriginal0 = Regex("""data-original="(.*?)"[^>]*?id="album_photo[^>]*?data-page="0"""")
    private val patternPhotoTags = Regex("""<meta name="keywords"[\s\S]*?content="(.*?)"""")
    private val patternPhotoSeriesId = Regex("""var series_id = (\d+);""")
    private val patternPhotoSort = Regex("""var sort = (\d+);""")
    private val patternPhotoPageArr = Regex("""var page_arr = (.*?);""")

    // HTML album patterns
    private val patternB64DecodeContent = Regex("""const html = base64DecodeUtf8\("(.*?)"\)""")
    private val patternAlbumId = Regex("""<span class="number">.*?：JM(\d+)</span>""")
    private val patternAlbumScrambleId = Regex("""var scramble_id = (\d+);""")
    private val patternAlbumName = Regex("""id="book-name"[^>]*?>([\s\S]*?)<""")
    private val patternAlbumDescription = Regex("""[叙敘]述：([\s\S]*?)</h2>""")
    private val patternAlbumEpisodeList = Regex("""data-album="(\d+)"[^>]*>[\s\S]*?第(\d+)[话話]([\s\S]*?)<[\s\S]*?>""")
    private val patternAlbumPageCount = Regex("""<span class="pagecount">.*?:(\d+)</span>""")
    private val patternAlbumPubDate = Regex(""">上架日期 : (.*?)</span>""")
    private val patternAlbumUpdateDate = Regex(""">更新日期 : (.*?)</span>""")
    private val patternTagA = Regex("""<a[^>]*?>\s*(\S*)\s*</a>""")
    private val patternAlbumWorksBlock = Regex("""<span itemprop="author" data-type="works">([\s\S]*?)</span>""")
    private val patternAlbumActorsBlock = Regex("""<span itemprop="author" data-type="actor">([\s\S]*?)</span>""")
    private val patternAlbumTagsBlock = Regex("""<span itemprop="genre" data-type="tags">([\s\S]*?)</span>""")
    private val patternAlbumAuthorsBlock = Regex("""<span itemprop="author" data-type="author">([\s\S]*?)</span>""")
    private val patternAlbumLikes = Regex("""<span id="albim_likes_\d+">(.*?)</span>""")
    private val patternAlbumViews = Regex("""<span>(.*?)</span>\r?\n *<span>(次觀看|观看次数|次观看次数)</span>""")
    private val patternAlbumCommentCount = Regex("""<div class="badge"[^>]*?id="total_video_comments">(\d+)</div>""")
    private val patternAlbumIsFavorite = Regex(
        """<a\s+[^>]*?(id="album_favorite_\d+"[^>]*?class="[^"]*?\bbtn-primary\b|class="[^"]*?\bbtn-primary\b[^>]*?id="album_favorite_\d+)[^>]*?>"""
    )
    private val patternAlbumLiked = Regex(
        """id=['"]love_likes_\d+['"][^>]*>\s*<i[^>]+style=['"][^'"]*color:\s*(red)[^'"]*['"]"""
    )

    // HTML page / ajax / daily patterns
    private val patternAjaxFavoriteMsg = Regex("""</button>(.*?)</div>""")
    private val patternFavoriteToastr = Regex("""<script>\s*toastr\['(success|error)'\]\("([^"]+)"\)\s*</script>""")
    private val patternCommentNextPage = Regex("""id=["']p_album_comments_\d+_(\d+)["']""")
    private val patternDailyId = Regex("""data-dailyid="(\d+)"""")
    private val patternSearchShortenFor = Regex("""<div class="well well-sm">([\s\S]*)<div class="row">""")
    private val patternSearchAlbumInfo = Regex(
        """<a href="/album/(\d+)/[\s\S]*?title="(.*?)"([\s\S]*?)<div class="title-truncate tags .*>([\s\S]*?)</div>"""
    )
    private val patternCategoryAlbumInfo = Regex(
        """<a href="/album/(\d+)/[^>]*>[^>]*?title="(.*?)"[^>]*>[ \n]*</a>[ \n]*<div class="label-loveicon">([\s\S]*?)<div class="clearfix">"""
    )
    private val patternSearchTags = Regex("""<a[^>]*?>(.*?)</a>""")
    private val patternSearchError = Regex("""<fieldset>\r?\n<legend>(.*?)</legend>\r?\n<div class=.*?>\r?\n(.*?)\r?\n</div>\r?\n</fieldset>""")
    private val patternSearchTotal = Regex("""class="text-white">(\d+)\+?</span>\s*(?:A漫|搜索結果|搜尋結果)""")
    private val patternFavoriteContent = Regex(
        """<div id="favorites_album_[^>]*?>[\s\S]*?<a href="/album/(\d+)/[^"]*">[\s\S]*?<div class="video-title title-truncate">([^<]*?)</div>"""
    )
    private val patternFavoriteTotal = Regex("""(?:總數|总数)\s*:\s*(\d+)\s*/\s*(\d+)""")
    private val patternFavoriteFolderSelect = Regex("""<select class="user-select" name="movefolder-fid">([\s\S]*)</select>""")
    private val patternFavoriteFolderOption = Regex("""<option value="(\d+)">([^<]*?)</option>""")
    private val patternHomeHotTagsBlock = Regex("""<div class="tag-hot tag-block">([\s\S]*?)</div>""")
    private val patternHomeSectionStart = Regex("""<h4 class="talk-title">[\s\S]*?<span[^>]*>([^<]+)</span>[\s\S]*?</h4>""")
    private val patternHomeMoreBtn = Regex("""<a[^>]*class="[^"]*talk-more-btn[^"]*"[^>]*href="([^"]*)"""")
    private val patternCardAlbumLink = Regex("""<a[^>]*href="[^"]*?/album/(\d+)/[^"]*"""")
    private val patternCardImageAttr = Regex("""(?:data-src|data-original)="([^"]*)"""")
    private val patternCardTitleAttr = Regex("""title="([^"]*)"""")
    private val patternCardVideoTitle = Regex("""<span class="video-title[^"]*">([\s\S]*?)</span>""")
    private val patternCardLikes = Regex("""<span[^>]*id="albim_likes_\d+"[^>]*>([^<]*)</span>""")
    private val patternCardAuthorBlock = Regex("""<div class="title-truncate[^"]*">([\s\S]*?)</div>""")
    private val patternCardUpdateBadge = Regex("""<div class="label-sub"[^>]*>""")
    private val patternSearchPaginationTotal = Regex("""class=["'][^"']*\bsearch-pagination-total\b[^"']*["'][^>]*>[\s\S]*?共\s*([\d,]+)\s*部""")
    private val patternWeekCategoryList = Regex(
        """<li class="week-time-item[^"]*">\s*<a[^>]*href="/week/(\d+)[^"]*"[^>]*>\s*<p class="week-title">([\s\S]*?)</p>\s*<p class="week-time">([\s\S]*?)</p>"""
    )
    private val patternWeekTypeNav = Regex("""<ul[^>]*\bnav-pills\b[^>]*>([\s\S]*?)</ul>""")
    private val patternWeekTypeItem = Regex("""<a[^>]*href="/week(?:/\d+)?\?type=([^"&]+)[^"]*"[^>]*>([\s\S]*?)</a>""")
    private val patternWeekAlbumBlock = Regex("""<div class="video-text-block[^>]*>([\s\S]*?)(?=<div class="video-text-block|$)""")
    private val patternTrackingForm = Regex("""<form\b[^>]*\bid=["']watch_form["'][^>]*>([\s\S]*?)</form>""")
    private val patternTrackingTotal = Regex("""[總总][數数]\s*[:：]\s*(\d+)""")
    private val patternRelatedComicsBlock = Regex("""<div[^>]*\bid=["']related_comics["'][^>]*>([\s\S]*)""")
    private val patternHtmlParagraph = Regex("""<p\b[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
    private val patternUserHeaderUsername = Regex("""class=["'][^"']*\bheader-username\b[^"']*["'][^>]*>([\s\S]*?)</div>""")
    private val patternUserHeaderAvatar = Regex("""<img[^>]*class=["'][^"']*\bheader-personal-avatar\b[^"']*["'][^>]*(?:src|data-src|data-original)=["']([^"']*)["']""")
    private val patternUserCurrentTitle = Regex("""class=["'][^"']*\buser-current-title\b[^"']*["'][^>]*>([\s\S]*?)</div>""")
    private val patternUserProfileExp = Regex("""class=["'][^"']*\bheader-profile-exp\b[^"']*["'][^>]*>([\s\S]*?)</div>""")
    private val patternUserProfileRow = Regex("""class=["'][^"']*\bheader-profile-row\b[^"']*["'][^>]*>([\s\S]*?)</div>""")
    private val patternWhitespace = Regex("""\s+""")

    const val HTML_AJAX_ADD_FAVORITE_AUTH_MSG = "您需要登錄到喜愛的圖片"
    const val HTML_AJAX_DEL_FAVORITE_AUTH_MSG = "刪除漫畫，請登入"
    const val HTML_AJAX_COMMENT_AUTH_MSG = "請登錄評論此影片"

    private val bracketMap = mapOf(
        '(' to ')',
        '[' to ']',
        '【' to '】',
        '（' to '）',
    )

    // ==================== ID / Domain / URL Helpers ====================

    fun parseToJmDomain(text: String): String {
        val trimmed = text.trim()
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            val match = patternJmDomain.find(trimmed)
                ?: throw JmException("无法解析域名: $text")
            return match.groupValues[1]
        }
        return trimmed.trim('/')
    }

    fun parseToJmId(text: String): String {
        if (text.isNotEmpty() && text.all { it.isDigit() }) {
            return text
        }
        if (text.length >= 2 && (text[0] == 'J' || text[0] == 'j') && (text[1] == 'M' || text[1] == 'm')) {
            val sub = text.substring(2)
            if (sub.isNotEmpty() && sub.all { it.isDigit() }) {
                return sub
            }
        }
        patternJmPaId1.find(text)?.let { return it.groupValues[2] }
        patternJmPaId2.find(text)?.let { return it.groupValues[1] }
        throw JmException("无法解析 jm 车号, 文本为: $text")
    }

    fun formatUrl(path: String, domain: String): String {
        require(domain.isNotBlank()) { "域名为空" }
        return if (domain.startsWith(JmConstants.PROTOCOL_HTTPS)) {
            "$domain$path"
        } else {
            "${JmConstants.PROTOCOL_HTTPS}$domain$path"
        }
    }

    fun formatAlbumUrl(aid: String, domain: String = "18comic.vip"): String =
        formatUrl("/album/$aid/", domain)

    fun getAlbumCoverUrl(
        albumId: String,
        imageDomain: String = JmConstants.DEFAULT_DOMAIN_IMAGE_LIST.first(),
        size: String = "",
    ): String {
        val id = parseToJmId(albumId)
        return formatUrl("/media/albums/$id$size.jpg", imageDomain)
    }

    data class ParsedMediaUrl(
        val mediaPath: String,
        val candidateDomains: List<String>,
    )

    fun parseJmMediaUrl(
        url: String,
        imageDomains: List<String>,
        preferOriginal: Boolean = true,
    ): ParsedMediaUrl? {
        val match = patternJmMediaUrl.matchEntire(url) ?: return null
        val origDomain = match.groupValues[1]
        val mediaPath = match.groupValues[2]

        val candidates = ArrayList<String>()
        if (preferOriginal) {
            candidates.add(origDomain)
        }
        for (raw in imageDomains) {
            if (raw.isBlank()) continue
            val domain = parseToJmDomain(raw)
            if (domain !in candidates) {
                candidates.add(domain)
            }
        }
        if (candidates.isEmpty()) {
            candidates.add(origDomain)
        }
        return ParsedMediaUrl(mediaPath, candidates)
    }

    fun compareVersions(v1: String, v2: String): Int {
        val parts1 = v1.split('.').map { it.toIntOrNull() ?: 0 }
        val parts2 = v2.split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return p1.compareTo(p2)
        }
        return 0
    }

    fun limitText(text: String, limit: Int): String =
        if (text.length <= limit) text else "${text.take(limit)}...(${text.length - limit})"

    // ==================== Title Tokenizing ====================

    fun parseOrigAlbumName(name: String): String? =
        tokenizeTitle(name).firstOrNull { word -> word.isNotEmpty() && word[0] !in bracketMap }

    fun tokenizeTitle(title: String): List<String> {
        val trimmed = title.trim()
        val result = ArrayList<String>()
        val buf = StringBuilder()

        fun flush(word: String? = null) {
            val w = word ?: buf.toString().trim()
            if (w.isNotEmpty()) {
                result.add(w)
            }
            buf.clear()
        }

        fun findRightPair(leftChar: Char, startIndex: Int): Int {
            val stack = ArrayDeque<Char>()
            stack.addLast(leftChar)
            var j = startIndex + 1
            while (j < trimmed.length && stack.isNotEmpty()) {
                val c = trimmed[j]
                if (c in bracketMap) {
                    stack.addLast(c)
                } else if (c == bracketMap[stack.last()]) {
                    stack.removeLast()
                }
                j++
            }
            return if (stack.isEmpty()) j else -1
        }

        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (c in bracketMap) {
                flush()
                val j = findRightPair(c, i)
                if (j == -1) {
                    buf.append(c)
                    i++
                } else {
                    flush(trimmed.substring(i, j))
                    i = j
                }
            } else {
                buf.append(c)
                i++
            }
        }
        flush()
        return result
    }

    // ==================== JSON Parsing ====================

    fun tryParseJsonObject(respText: String): JsonObject {
        val text = respText.trim().trimStart('\uFEFF')
        if (text.startsWith('{') && text.endsWith('}')) {
            return json.parseToJsonElement(text).jsonObject
        }
        for (match in patternApiJsonObject.findAll(text)) {
            try {
                return json.parseToJsonElement(match.value).jsonObject
            } catch (_: Exception) {
                // Keep scanning for a valid JSON object
            }
        }
        throw JmJsonException("未解析出 json 数据: ${limitText(respText, 200)}", responseBody = respText)
    }

    fun tryParseJsonArray(respText: String): JsonArray {
        val text = respText.trim().trimStart('\uFEFF')
        if (text.startsWith('[') && text.endsWith(']')) {
            return json.parseToJsonElement(text).jsonArray
        }
        throw JmJsonException("未解析出 json 数组: ${limitText(respText, 200)}", responseBody = respText)
    }

    // ==================== API JSON Adapters ====================

    fun parseApiAlbum(data: JsonObject): JmAlbumDetail {
        val albumId = data.str("id")
        val name = data.str("name").trim()
        val seriesArr = data["series"] as? JsonArray ?: JsonArray(emptyList())
        val rawEpisodes = seriesArr.map { elem ->
            val ch = elem.jsonObject
            JmEpisode(
                photoId = ch.str("id"),
                sort = ch.int("sort", 1),
                title = ch.str("name").trim(),
            )
        }
        val episodes = normalizeEpisodes(rawEpisodes, albumId, name)

        val relatedArr = data["related_list"] as? JsonArray ?: JsonArray(emptyList())
        val related = relatedArr.map { elem ->
            val r = elem.jsonObject
            JmRelatedAlbum(
                id = r.str("id"),
                name = r.str("name"),
                author = r.str("author"),
                description = r.str("description"),
                image = r.str("image"),
            )
        }

        val addTimeSec = data.str("addtime").toLongOrNull() ?: 0L
        val pubDate = if (addTimeSec > 0L) formatDateYmd(addTimeSec) else ""

        return JmAlbumDetail(
            albumId = albumId,
            scrambleId = "0",
            name = name,
            episodeList = episodes,
            pageCount = data.int("total_photos", 0),
            pubDate = pubDate,
            updateDate = "0",
            likes = data.str("likes"),
            views = data.str("total_views"),
            commentCount = data.int("comment_total", 0),
            works = data.strList("works"),
            actors = data.strList("actors"),
            authors = data.strList("author"),
            tags = data.strList("tags"),
            relatedList = related,
            description = data.str("description").trim(),
            isFavorite = data.bool("is_favorite", false),
            liked = data.bool("liked", false),
            seriesId = data.str("series_id", "0"),
        )
    }

    fun parseApiPhoto(data: JsonObject, fallbackImageDomain: String): JmPhotoDetail {
        val photoId = data.str("id")
        val seriesArr = data["series"] as? JsonArray ?: JsonArray(emptyList())
        var sort = 1
        for (elem in seriesArr) {
            val ch = elem.jsonObject
            if (ch.str("id").toIntOrNull() == photoId.toIntOrNull()) {
                sort = ch.int("sort", 1)
                break
            }
        }
        return JmPhotoDetail(
            photoId = photoId,
            name = data.str("name").trim(),
            seriesId = data.str("series_id", "0"),
            sort = sort,
            rawTags = data.str("tags"),
            pageArr = data.strList("images"),
            dataOriginalDomain = fallbackImageDomain,
        )
    }

    fun parseApiSearchPage(data: JsonObject, pageNumber: Int? = null): JmSearchPage {
        val total = data.int("total", 0)
        val contentArr = data["content"] as? JsonArray ?: JsonArray(emptyList())
        return JmSearchPage(
            items = parseApiSummaryList(contentArr),
            total = total,
            pageNumber = pageNumber,
        )
    }

    fun parseApiFavoritePage(data: JsonObject, pageNumber: Int? = null): JmFavoritePage {
        val total = data.int("total", 0)
        val listArr = data["list"] as? JsonArray ?: JsonArray(emptyList())
        val folderArr = data["folder_list"] as? JsonArray ?: JsonArray(emptyList())
        val folders = folderArr.map { elem ->
            val obj = elem.jsonObject
            JmFavoriteFolder(
                fid = obj.str("FID"),
                name = obj.str("name"),
                uid = obj.strOrNull("UID"),
            )
        }
        return JmFavoritePage(
            items = parseApiSummaryList(listArr),
            folders = folders,
            total = total,
            pageNumber = pageNumber,
        )
    }

    fun parseApiCommentPage(data: JsonObject, pageNumber: Int? = null): JmCommentPage {
        fun parseComment(obj: JsonObject): JmComment {
            val parentCid = obj.strOrNull("parent_CID")?.takeUnless { it == "0" }
            val spoilerRaw = obj.strOrNull("spoiler")
            val isSpoiler = obj.boolOrNull("is_spoiler") ?: (spoilerRaw == "2")
            val replyArr = obj["replys"] as? JsonArray ?: JsonArray(emptyList())
            return JmComment(
                commentId = obj.str("CID"),
                albumId = obj.strOrNull("AID"),
                userId = obj.strOrNull("UID"),
                parentCommentId = parentCid,
                content = htmlToPlainText(obj.str("content")).trim(),
                username = obj.strOrNull("username"),
                nickname = obj.strOrNull("nickname"),
                isSpoiler = isSpoiler,
                createdAt = obj.strOrNull("addtime"),
                likes = obj.intOrNull("likes"),
                replies = replyArr.map { parseComment(it.jsonObject) },
            )
        }

        val listArr = data["list"] as? JsonArray ?: JsonArray(emptyList())
        return JmCommentPage(
            comments = listArr.map { parseComment(it.jsonObject) },
            total = data.intOrNull("total"),
            pageNumber = pageNumber,
        )
    }

    fun parseApiDailyInfo(data: JsonObject): JmDailyInfo {
        val recordMatrix = (data["record"] as? JsonArray)?.map { weekElem ->
            (weekElem as? JsonArray)?.map { dayElem ->
                val day = dayElem.jsonObject
                JmDailyRecordDay(
                    date = day.str("date"),
                    signed = day.boolOrNull("signed"),
                    bonus = day.bool("bonus", false),
                )
            } ?: emptyList()
        } ?: emptyList()

        return JmDailyInfo(
            dailyId = data.strOrNull("daily_id"),
            eventName = data.strOrNull("event_name"),
            currentProgress = data.strOrNull("currentProgress"),
            threeDaysCoin = data.strOrNull("three_days_coin"),
            threeDaysExp = data.strOrNull("three_days_exp"),
            sevenDaysCoin = data.strOrNull("seven_days_coin"),
            sevenDaysExp = data.strOrNull("seven_days_exp"),
            backgroundPc = data.strOrNull("background_pc"),
            backgroundPhone = data.strOrNull("background_phone"),
            records = recordMatrix,
        )
    }

    fun parseApiLoginResult(
        username: String,
        data: JsonObject,
        cookies: Map<String, String>,
    ): JmLoginResult = JmLoginResult(
        username = username,
        uid = data.strOrNull("uid"),
        email = data.strOrNull("email"),
        emailVerified = data.strOrNull("emailverified"),
        photo = data.strOrNull("photo"),
        fname = data.strOrNull("fname"),
        gender = data.strOrNull("gender"),
        message = data.strOrNull("message"),
        coin = data.intOrNull("coin"),
        albumFavorites = data.intOrNull("album_favorites"),
        albumFavoritesMax = data.intOrNull("album_favorites_max"),
        avs = data.strOrNull("s"),
        jwtToken = data.strOrNull("jwttoken")?.takeIf { it.isNotBlank() },
        levelName = data.strOrNull("level_name"),
        level = data.intOrNull("level"),
        nextLevelExp = data.intOrNull("nextLevelExp"),
        exp = data.strOrNull("exp"),
        expPercent = data.intOrNull("expPercent"),
        cookies = cookies,
    )

    private fun parseApiSummaryList(arr: JsonArray): List<JmAlbumSummary> =
        arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isEmpty()) return@mapNotNull null
            JmAlbumSummary(
                id = id,
                name = obj.str("name").ifEmpty { obj.str("title") },
                author = obj.str("author"),
                description = obj.str("description"),
                image = obj.str("image"),
                category = obj["category"]?.let { it as? JsonObject }?.let {
                    JmCategoryRef(it.str("id"), it.str("title"))
                },
                categorySub = obj["category_sub"]?.let { it as? JsonObject }?.let {
                    JmCategoryRef(it.str("id"), it.str("title"))
                },
                tags = obj.strList("tags"),
                latestEp = obj.strOrNull("latest_ep")?.takeIf { it.isNotBlank() }
                    ?: obj.strOrNull("last_chapter_title")?.takeIf { it.isNotBlank() },
                latestEpAid = obj.strOrNull("latest_ep_aid"),
                updateAt = obj.strOrNull("update_at")?.toLongOrNull(),
                likes = obj.strOrNull("likes"),
                liked = obj.bool("liked", false),
                isFavorite = obj.bool("is_favorite", false),
            )
        }

    fun parseApiPromoteSections(elem: JsonElement): List<JmPromoteSection> {
        val arr = when (elem) {
            is JsonArray -> elem
            is JsonObject -> (elem["list"] as? JsonArray) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { sectionElem ->
            val obj = sectionElem as? JsonObject ?: return@mapNotNull null
            val contentArr = obj["content"] as? JsonArray ?: JsonArray(emptyList())
            JmPromoteSection(
                id = obj.str("id"),
                title = obj.str("title"),
                type = obj.str("type"),
                slug = obj.strOrNull("slug"),
                items = parseApiSummaryList(contentArr),
            )
        }
    }

    fun parseApiPromoteListPage(
        elem: JsonElement,
        pageNumber: Int,
        pageSize: Int = JmConstants.PAGE_SIZE_PROMOTE_LIST,
    ): JmPromoteListPage {
        return when (elem) {
            is JsonArray -> {
                val items = parseApiSummaryList(elem)
                JmPromoteListPage(
                    items = items,
                    total = items.size,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )
            }
            is JsonObject -> {
                val listArr = elem["list"] as? JsonArray ?: JsonArray(emptyList())
                val items = parseApiSummaryList(listArr)
                val total = elem.intOrNull("total") ?: items.size
                JmPromoteListPage(
                    items = items,
                    total = total,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )
            }
            else -> JmPromoteListPage(
                items = emptyList(),
                total = 0,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
        }
    }

    fun parseApiHotTags(elem: JsonElement): List<String> {
        val arr = when (elem) {
            is JsonArray -> elem
            is JsonObject -> (elem["list"] as? JsonArray)
                ?: (elem["tags"] as? JsonArray)
                ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> (item.strOrNull("name") ?: item.strOrNull("tag"))?.trim()?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }
    }

    fun parseApiLikeResult(data: JsonObject): JmLikeResult {
        val status = data.str("status")
        val msg = data.str("msg")
        return JmLikeResult(
            success = status.equals("success", ignoreCase = true) || status.equals("ok", ignoreCase = true),
            message = msg,
            status = status,
        )
    }

    // ==================== HTML Parsers ====================

    fun analyseJmPubHtml(html: String, domainKeywords: List<String> = listOf("jm", "comic")): List<String> =
        patternHtmlPubDomain.findAll(html)
            .map { it.value }
            .filter { domain -> domainKeywords.any { kw -> kw in domain } }
            .toList()

    fun parseJmBase64Html(respText: String): String {
        val b64 = patternB64DecodeContent.find(respText)?.groupValues?.get(1) ?: return respText
        return String(Base64.decode(b64), Charsets.UTF_8)
    }

    fun parseHtmlAlbum(rawHtml: String): JmAlbumDetail {
        val html = parseJmBase64Html(rawHtml)
        val albumId = requireMatch(html, patternAlbumId, "album_id")
        val scrambleId = requireMatch(html, patternAlbumScrambleId, "scramble_id")
        val name = requireMatch(html, patternAlbumName, "name").trim()
        val description = requireMatch(html, patternAlbumDescription, "description").trim()
        val rawEpisodes = patternAlbumEpisodeList.findAll(html).map { m ->
            JmEpisode(
                photoId = m.groupValues[1],
                sort = m.groupValues[2].toIntOrNull() ?: 1,
                title = m.groupValues[3].trim(),
            )
        }.toList()
        val episodes = normalizeEpisodes(rawEpisodes, albumId, name)
        val pageCount = requireMatch(html, patternAlbumPageCount, "page_count").toInt()
        val pubDate = requireMatch(html, patternAlbumPubDate, "pub_date")
        val updateDate = requireMatch(html, patternAlbumUpdateDate, "update_date")
        val works = matchBlockLinks(html, patternAlbumWorksBlock, "works")
        val actors = matchBlockLinks(html, patternAlbumActorsBlock, "actors")
        val tags = matchBlockLinks(html, patternAlbumTagsBlock, "tags")
        val authors = matchBlockLinks(html, patternAlbumAuthorsBlock, "authors")
        val likes = requireMatch(html, patternAlbumLikes, "likes")
        val views = requireMatch(html, patternAlbumViews, "views")
        val commentCount = patternAlbumCommentCount.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val isFavorite = patternAlbumIsFavorite.containsMatchIn(html)
        val liked = patternAlbumLiked.containsMatchIn(html)

        return JmAlbumDetail(
            albumId = albumId,
            scrambleId = scrambleId,
            name = name,
            episodeList = episodes,
            pageCount = pageCount,
            pubDate = pubDate,
            updateDate = updateDate,
            likes = likes,
            views = views,
            commentCount = commentCount,
            works = works,
            actors = actors,
            authors = authors,
            tags = tags,
            relatedList = parseHtmlRelatedComics(html),
            description = description,
            isFavorite = isFavorite,
            liked = liked,
        )
    }

    fun parseHtmlPhoto(html: String): JmPhotoDetail {
        val photoId = requireMatch(html, patternPhotoId, "photo_id")
        val scrambleId = requireMatch(html, patternPhotoScrambleId, "scramble_id")
        val name = requireMatch(html, patternPhotoName, "name").trim()
        val domain = requireMatch(html, patternPhotoDomain, "data_original_domain")
        val dataOriginal0 = requireMatch(html, patternPhotoDataOriginal0, "data_original_0")
        val rawTags = requireMatch(html, patternPhotoTags, "tags")
        val seriesId = requireMatch(html, patternPhotoSeriesId, "series_id")
        val sort = requireMatch(html, patternPhotoSort, "sort").toInt()
        val pageArrRaw = requireMatch(html, patternPhotoPageArr, "page_arr")
        val pageArr = json.parseToJsonElement(pageArrRaw).jsonArray.mapNotNull { it.jsonPrimitiveContentOrNull() }

        return JmPhotoDetail(
            photoId = photoId,
            name = name,
            seriesId = seriesId,
            sort = sort,
            rawTags = rawTags,
            scrambleId = scrambleId,
            pageArr = pageArr,
            dataOriginalDomain = domain,
            dataOriginal0 = dataOriginal0,
        )
    }

    fun parseHtmlSearchPage(html: String, pageNumber: Int? = null): JmSearchPage {
        patternSearchError.find(html)?.let { match ->
            throw JmParseException(
                message = "${match.groupValues[1]}: ${match.groupValues[2]}",
                pattern = patternSearchError.pattern,
                rawText = html,
            )
        }
        val narrowed = patternSearchShortenFor.find(html)?.groupValues?.get(1) ?: html
        val paginationTotal = patternSearchPaginationTotal.find(html)?.groupValues?.get(1)
            ?.replace(",", "")?.toIntOrNull()
        val legacyTotal = patternSearchTotal.find(narrowed)?.groupValues?.get(1)?.toIntOrNull()
        if (paginationTotal == null && legacyTotal == null && patternSearchShortenFor.find(html) == null) {
            throw JmParseException("未匹配到搜索结果", patternSearchShortenFor.pattern, html)
        }

        val items = patternSearchAlbumInfo.findAll(narrowed).map { m ->
            val albumId = m.groupValues[1]
            val title = m.groupValues[2]
            val tagText = m.groupValues[4]
            val tags = patternSearchTags.findAll(tagText).map { it.groupValues[1] }.toList()
            JmAlbumSummary(id = albumId, name = title, tags = tags)
        }.toList()
        val total = paginationTotal ?: legacyTotal ?: items.size

        return JmSearchPage(items = items, total = total, pageNumber = pageNumber)
    }

    fun parseHtmlCategoryPage(html: String, pageNumber: Int? = null): JmCategoryPage {
        val paginationTotal = patternSearchPaginationTotal.find(html)?.groupValues?.get(1)
            ?.replace(",", "")?.toIntOrNull()
        val total = paginationTotal ?: patternSearchTotal.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val items = patternCategoryAlbumInfo.findAll(html).map { m ->
            val albumId = m.groupValues[1]
            val title = m.groupValues[2]
            val tagText = m.groupValues[3]
            val tags = patternSearchTags.findAll(tagText).map { it.groupValues[1] }.toList()
            JmAlbumSummary(id = albumId, name = title, tags = tags)
        }.toList()
        return JmCategoryPage(items = items, total = total, pageNumber = pageNumber)
    }

    fun parseHtmlFavoritePage(html: String, pageNumber: Int? = null): JmFavoritePage {
        val total = requireMatch(html, patternFavoriteTotal, "favorite_total").toInt()
        val items = patternFavoriteContent.findAll(html).map { m ->
            JmAlbumSummary(id = m.groupValues[1], name = m.groupValues[2])
        }.toList()

        val selectBlock = requireMatch(html, patternFavoriteFolderSelect, "favorite_folder_list")
        val folders = patternFavoriteFolderOption.findAll(selectBlock).map { m ->
            JmFavoriteFolder(fid = m.groupValues[1], name = m.groupValues[2])
        }.toList()

        return JmFavoritePage(items = items, folders = folders, total = total, pageNumber = pageNumber)
    }

    fun parseHtmlCommentPage(data: JsonObject, pageNumber: Int? = null): JmCommentPage {
        val rawHtml = data.strOrNull("code") ?: run {
            val msgElem = data["message"]
            when (msgElem) {
                is JsonArray -> msgElem.joinToString("") { it.jsonPrimitiveContentOrNull().orEmpty() }
                else -> msgElem?.jsonPrimitiveContentOrNull().orEmpty()
            }
        }
        val comments = parseHtmlComments(rawHtml)
        return JmCommentPage(
            comments = comments,
            total = null,
            pageNumber = pageNumber,
            rawHtml = rawHtml,
        )
    }

    fun hasHtmlCommentNextPage(rawHtml: String?, currentPage: Int): Boolean {
        if (rawHtml.isNullOrEmpty()) return false
        return patternCommentNextPage.findAll(rawHtml).any {
            it.groupValues[1].toIntOrNull() == currentPage + 1
        }
    }

    fun parseHtmlDailyInfo(data: JsonObject): JmDailyInfo {
        val dateArray = (data["dateArray"] as? JsonArray)?.mapNotNull { it.jsonPrimitiveContentOrNull()?.toIntOrNull() }
            ?: emptyList()
        val dateMiss = (data["dateMiss"] as? JsonArray)?.mapNotNull { it.jsonPrimitiveContentOrNull()?.toIntOrNull() }
            ?: emptyList()
        val dateEvent = (data["dateEvent"] as? JsonArray)?.mapNotNull { it.jsonPrimitiveContentOrNull() }
            ?: emptyList()
        return JmDailyInfo(
            backgroundPc = data.strOrNull("pc_img"),
            backgroundPhone = data.strOrNull("mb_img"),
            dateArray = dateArray,
            dateMiss = dateMiss,
            dateEvent = dateEvent,
            oldStep = data.intOrNull("oldStep"),
            isFinishedToday = data.strOrNull("error") == "finished",
        )
    }

    fun parseDailyId(html: String): String? =
        patternDailyId.find(html)?.groupValues?.get(1)

    fun parseScrambleIdFromHtml(html: String): String? =
        patternAlbumScrambleId.find(html)?.groupValues?.get(1)

    fun parseAjaxAlertMsg(rawMsg: String?): String {
        if (rawMsg == null) return ""
        val unescaped = decodeUnicodeEscapes(rawMsg).replace("""\/""", "/")
        return patternAjaxFavoriteMsg.find(unescaped)?.groupValues?.get(1) ?: unescaped
    }

    fun parseHtmlFavoriteToastr(html: String): Pair<String?, Boolean> {
        val matches = patternFavoriteToastr.findAll(html).toList()
        for (m in matches) {
            if (m.groupValues[1] == "error") {
                return m.groupValues[2] to false
            }
        }
        val hasSuccess = matches.any { m ->
            m.groupValues[1] == "success" && !m.groupValues[2].startsWith("Welcome ")
        }
        return null to hasSuccess
    }

    fun parseHtmlHomePage(html: String): JmHomePage {
        val hotTags = patternHomeHotTagsBlock.find(html)?.groupValues?.get(1)?.let { block ->
            patternSearchTags.findAll(block)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()
        } ?: emptyList()

        val headings = patternHomeSectionStart.findAll(html).toList()
        val sections = ArrayList<JmPromoteSection>()
        for (idx in headings.indices) {
            val match = headings[idx]
            val title = unescapeHtmlEntities(match.groupValues[1]).trim()
            val sectionStart = match.range.first
            val sectionEnd = if (idx + 1 < headings.size) headings[idx + 1].range.first else html.length
            val sectionHtml = html.substring(sectionStart, sectionEnd)

            val items = parseHtmlAlbumCards(sectionHtml)
            if (items.isEmpty()) continue

            val moreHref = patternHomeMoreBtn.find(sectionHtml)?.groupValues?.get(1)
            val (id, type, slug) = inferSectionMetadata(moreHref)
            sections.add(
                JmPromoteSection(
                    id = id,
                    title = title,
                    type = type,
                    slug = slug,
                    moreHref = moreHref,
                    items = items,
                )
            )
        }
        return JmHomePage(sections = sections, hotTags = hotTags)
    }

    fun parseHtmlPromoteListPage(
        html: String,
        pageNumber: Int,
        pageSize: Int = JmConstants.PAGE_SIZE_PROMOTE_LIST,
    ): JmPromoteListPage {
        val total = patternSearchTotal.find(html)?.groupValues?.get(1)?.toIntOrNull()
        val items = parseHtmlAlbumCards(html)
        return JmPromoteListPage(
            items = items,
            total = total ?: items.size,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }

    fun parseHtmlVoteAlbumResult(data: JsonObject): JmLikeResult {
        val msg = data.str("msg")
        val likes = data.strOrNull("likes")
        val success = msg.contains("成功") || msg.contains("已") || likes != null
        return JmLikeResult(
            success = success,
            message = msg,
            status = if (success) "success" else "error",
            likes = likes,
        )
    }

    // ==================== 94d2edf & Novel Parsers ====================

    fun parseApiWeekInfo(data: JsonObject): JmWeekInfo {
        val rawCategories = data["categories"] as? JsonArray ?: JsonArray(emptyList())
        val categories = rawCategories.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isEmpty()) return@mapNotNull null
            JmWeekCategory(
                id = id,
                title = obj.str("title"),
                time = obj.str("time"),
            )
        }
        val rawTypes = data["type"] as? JsonArray ?: JsonArray(emptyList())
        val types = rawTypes.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            val title = obj.str("title").trim()
            if (id.isEmpty() || id == "hanman" || title.isEmpty()) return@mapNotNull null
            JmWeekTypeOption(id = id, title = title)
        }
        return JmWeekInfo(categories = categories, types = types)
    }

    fun parseApiWeekPage(data: JsonObject, page: Int? = null): JmWeekPage {
        val total = data.int("total", 0)
        val arr = data["list"] as? JsonArray ?: JsonArray(emptyList())
        val items = parseApiSummaryList(arr)
        return JmWeekPage(items = items, total = total, pageNumber = page)
    }

    fun parseHtmlWeekInfo(html: String): JmWeekInfo {
        val categories = patternWeekCategoryList.findAll(html).map { m ->
            JmWeekCategory(
                id = m.groupValues[1],
                title = unescapeHtmlEntities(htmlToPlainText(m.groupValues[2])).trim(),
                time = patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(m.groupValues[3])), " ").trim(),
            )
        }.toList()
        if (categories.isEmpty()) {
            throw JmParseException("未匹配到每周必看期数列表", patternWeekCategoryList.pattern, html)
        }
        var types: List<JmWeekTypeOption> = emptyList()
        for (nav in patternWeekTypeNav.findAll(html)) {
            val matched = patternWeekTypeItem.findAll(nav.groupValues[1]).mapNotNull { m ->
                val tid = m.groupValues[1].trim()
                val title = unescapeHtmlEntities(htmlToPlainText(m.groupValues[2])).trim()
                if (tid.isEmpty() || title.isEmpty()) null else JmWeekTypeOption(tid, title)
            }.toList()
            if (matched.isNotEmpty()) {
                types = matched
                break
            }
        }
        return JmWeekInfo(categories = categories, types = types)
    }

    fun parseHtmlWeekPage(html: String, page: Int? = null): JmWeekPage {
        if (!patternWeekCategoryList.containsMatchIn(html)) {
            throw JmParseException("未匹配到每周必看页面内容", patternWeekCategoryList.pattern, html)
        }
        val items = patternWeekAlbumBlock.findAll(html).mapNotNull { m ->
            val block = m.groupValues[1]
            val id = patternCardAlbumLink.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
            val image = patternCardImageAttr.find(block)?.groupValues?.get(1).orEmpty()
            val titleNode = Regex("""<(?:p|span)\s+class=["'][^"']*\bvideo-title\b[^"']*["'][^>]*>([\s\S]*?)</(?:p|span)>""")
                .find(block)?.groupValues?.get(1)
                ?: patternCardTitleAttr.find(block)?.groupValues?.get(1)
                .orEmpty()
            val name = unescapeHtmlEntities(htmlToPlainText(titleNode)).trim()
            val authorBlock = Regex("""<(?:p|div)\s+class=["'][^"']*\btitle-truncate\b(?![^"']*\btags\b)[^"']*["'][^>]*>([\s\S]*?)</(?:p|div)>""")
                .find(block)?.groupValues?.get(1).orEmpty()
            val authors = patternSearchTags.findAll(authorBlock)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
            val tagBlock = Regex("""<div\s+class=["'][^"']*\btitle-truncate\s+tags\b[^"']*["'][^>]*>([\s\S]*?)</div>""")
                .find(block)?.groupValues?.get(1).orEmpty()
            val tags = patternSearchTags.findAll(tagBlock)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()
            JmAlbumSummary(
                id = id,
                name = name,
                author = authors,
                image = image,
                tags = tags,
            )
        }.toList()
        return JmWeekPage(items = items, total = items.size, pageNumber = page)
    }

    fun parseApiTrackingPage(elem: JsonElement, page: Int? = null): JmTrackingPage {
        return when (elem) {
            is JsonArray -> {
                val items = parseApiSummaryList(elem)
                JmTrackingPage(items = items, total = items.size, pageNumber = page)
            }
            is JsonObject -> {
                val arr = (elem["item"] as? JsonArray)
                    ?: (elem["list"] as? JsonArray)
                    ?: (elem["content"] as? JsonArray)
                    ?: JsonArray(emptyList())
                val items = parseApiSummaryList(arr)
                val total = elem.intOrNull("totalCnt") ?: elem.intOrNull("total") ?: items.size
                JmTrackingPage(items = items, total = total, pageNumber = page)
            }
            else -> JmTrackingPage(items = emptyList(), total = 0, pageNumber = page)
        }
    }

    fun parseHtmlTrackingPage(html: String, page: Int? = null): JmTrackingPage {
        val watchFormMatch = patternTrackingForm.find(html)
            ?: throw JmParseException("未匹配到追更列表页面", patternTrackingForm.pattern, html)
        val formBody = watchFormMatch.groupValues[1]
        val cardChunks = formBody.split(Regex("""(?=<div\s+class=["'][^"']*\b(?:list-col|row)\b[^"']*["'])"""))
        val items = ArrayList<JmAlbumSummary>()
        for (chunk in cardChunks) {
            val id = patternCardAlbumLink.find(chunk)?.groupValues?.get(1) ?: continue
            val image = patternCardImageAttr.find(chunk)?.groupValues?.get(1).orEmpty()
            val titleRaw = Regex("""class=["'][^"']*\b(?:image-item-text|video-title)\b[^"']*["'][^>]*>([\s\S]*?)</""")
                .find(chunk)?.groupValues?.get(1)
                ?: patternCardTitleAttr.find(chunk)?.groupValues?.get(1)
                .orEmpty()
            val name = unescapeHtmlEntities(htmlToPlainText(titleRaw)).trim()
            val authorBlock = patternCardAuthorBlock.find(chunk)?.groupValues?.get(1).orEmpty()
            val author = patternSearchTags.findAll(authorBlock)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
            items.add(JmAlbumSummary(id = id, name = name, author = author, image = image))
        }
        val total = patternTrackingTotal.find(html)?.groupValues?.get(1)?.toIntOrNull()
        val nextMarker = page?.let { "page=${it + 1}" }
        val hasNextPage = nextMarker != null && html.contains(nextMarker)
        return if (total != null) {
            JmTrackingPage(items = items, total = total, pageNumber = page)
        } else {
            JmTrackingPage(items = items, total = items.size, pageNumber = page, hasNextPage = hasNextPage)
        }
    }

    fun parseApiUserProfile(data: JsonObject): JmUserProfile {
        val fields = linkedMapOf<String, String>()
        for ((key, value) in data) {
            if (key in JmConstants.USER_PROFILE_EXCLUDED_KEYS) continue
            val text = when (value) {
                is JsonPrimitive -> value.contentOrNull.orEmpty()
                else -> value.toString()
            }
            if (text.isNotEmpty()) {
                fields[key] = text
            }
        }
        return JmUserProfile(
            userId = data.str("uid").ifEmpty { data.str("id") },
            username = data.str("username").ifEmpty { data.str("fname") },
            avatar = data.str("avatar").ifEmpty { data.str("photo") },
            level = data.str("level").ifEmpty { data.str("level_name") },
            exp = data.str("exp"),
            fields = fields,
        )
    }

    fun parseHtmlUserProfile(html: String): JmUserProfile {
        val headerUserRaw = patternUserHeaderUsername.find(html)?.groupValues?.get(1).orEmpty()
        val username = patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(headerUserRaw)), " ").trim()
        val avatar = patternUserHeaderAvatar.find(html)?.groupValues?.get(1).orEmpty().trim()
        val level = patternUserCurrentTitle.find(html)?.groupValues?.get(1)
            ?.let { patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(it)), " ").trim() }
            .orEmpty()
        val exp = patternUserProfileExp.find(html)?.groupValues?.get(1)
            ?.let { patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(it)), " ").trim() }
            .orEmpty()
        if (username.isEmpty() && level.isEmpty() && !html.contains("header-profile-rows")) {
            throw JmParseException("未匹配到用户资料页面", patternUserHeaderUsername.pattern, html)
        }
        val fields = linkedMapOf<String, String>()
        for (rowMatch in patternUserProfileRow.findAll(html)) {
            val rowHtml = rowMatch.groupValues[1]
            val keyRaw = Regex("""(?:class=["'][^"']*\bheader-profile-row-name\b[^"']*["'][^>]*>([\s\S]*?)</|<label[^>]*>([\s\S]*?)</label>)""")
                .find(rowHtml)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()
            val valRaw = Regex("""(?:class=["'][^"']*\bheader-profile-row-value\b[^"']*["'][^>]*>([\s\S]*?)</|<span[^>]*>([\s\S]*?)</span>)""")
                .find(rowHtml)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }.orEmpty()
            val key = patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(keyRaw)), " ").trim()
            if (key.isEmpty() || key in JmConstants.USER_PROFILE_EXCLUDED_KEYS) continue
            val value = patternWhitespace.replace(unescapeHtmlEntities(htmlToPlainText(valRaw)), " ").trim()
            fields[key] = value
        }
        return JmUserProfile(
            username = username,
            avatar = avatar,
            level = level,
            exp = exp,
            fields = fields,
        )
    }

    fun parseApiFavoriteTags(elem: JsonElement): List<String> = parseApiHotTags(elem)

    fun parseHtmlRelatedComics(html: String): List<JmRelatedAlbum> {
        val block = patternRelatedComicsBlock.find(html)?.groupValues?.get(1) ?: return emptyList()
        val cards = block.split(Regex("""(?=<div\b)"""))
        val seenIds = LinkedHashSet<String>()
        val result = ArrayList<JmRelatedAlbum>()
        for (card in cards) {
            val id = patternCardAlbumLink.find(card)?.groupValues?.get(1) ?: continue
            if (!seenIds.add(id)) continue
            val image = patternCardImageAttr.find(card)?.groupValues?.get(1).orEmpty()
            val h3 = Regex("""<h3[^>]*>([\s\S]*?)</h3>""").find(card)?.groupValues?.get(1)
            val spanTitle = patternCardVideoTitle.find(card)?.groupValues?.get(1)
            val name = unescapeHtmlEntities(htmlToPlainText((h3 ?: spanTitle ?: patternCardTitleAttr.find(card)?.groupValues?.get(1)).orEmpty())).trim()
            val authorBlock = Regex("""<div[^>]*class=["'][^"']*\btitle-truncate\b(?![^"']*\btags\b)[^"']*["'][^>]*>([\s\S]*?)</div>""")
                .find(card)?.groupValues?.get(1).orEmpty()
            val authors = patternSearchTags.findAll(authorBlock)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
            result.add(JmRelatedAlbum(id = id, name = name, author = authors, image = image))
        }
        return result
    }

    fun parseApiNovelDetail(data: JsonObject): JmNovelDetail {
        val novelId = data.str("id")
        val rawDesc = data.str("description")
        val description = splitHtmlParagraphs(rawDesc).joinToString("\n\n")
        val seriesArr = data["series"] as? JsonArray ?: JsonArray(emptyList())
        val chapters = seriesArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val ncid = obj.str("NCID").ifEmpty { obj.str("ncid") }
            if (ncid.isEmpty()) return@mapNotNull null
            JmNovelChapter(
                id = obj.str("id"),
                ncid = ncid,
                title = unescapeHtmlEntities(obj.str("title").ifEmpty { obj.str("name") }).trim(),
                sort = obj.int("sort", 0),
                needBuy = obj.bool("is_need_buy_nc", false),
                isBuyOk = obj.bool("is_buy_ok", false),
                isNew = obj.bool("new", false),
            )
        }.sortedBy { it.sort }
        val relatedArr = data["related_list"] as? JsonArray ?: JsonArray(emptyList())
        val related = relatedArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rid = obj.str("id")
            if (rid.isEmpty()) return@mapNotNull null
            JmRelatedAlbum(
                id = rid,
                name = unescapeHtmlEntities(obj.str("name").ifEmpty { obj.str("title") }).trim(),
                author = unescapeHtmlEntities(obj.str("author")).trim(),
                description = splitHtmlParagraphs(obj.str("description")).joinToString("\n"),
                image = obj.str("image"),
            )
        }
        val views = data.strOrNull("total_views")?.replace(",", "")?.toLongOrNull() ?: 0L
        val likes = data.strOrNull("likes")?.replace(",", "")?.toLongOrNull() ?: 0L
        val rawAdd = data.str("addtime")
        val addTime = rawAdd.toLongOrNull()?.let { formatDateYmd(it) } ?: rawAdd
        val rawUpdate = data.str("update_time")
        val updateTime = rawUpdate.toLongOrNull()?.let { formatDateYmd(it) } ?: rawUpdate
        return JmNovelDetail(
            novelId = novelId,
            title = unescapeHtmlEntities(data.str("name").ifEmpty { data.str("title") }).trim(),
            author = unescapeHtmlEntities(data.str("author")).trim(),
            coverPath = data.str("images").ifEmpty { data.str("image") }.trim(),
            description = description,
            serialStatus = data.str("serial_status"),
            views = views,
            likes = likes,
            addTime = addTime,
            updateTime = updateTime,
            tags = data.strList("tags").map { unescapeHtmlEntities(it).trim() },
            chapters = chapters,
            relatedList = related,
        )
    }

    fun parseApiNovelChapter(ncid: String, data: JsonObject): JmNovelChapterContent {
        val rawContent = data.str("content")
        val paragraphs = splitHtmlParagraphs(rawContent)
        return JmNovelChapterContent(
            ncid = ncid,
            title = unescapeHtmlEntities(data.str("name").ifEmpty { data.str("title") }).trim(),
            rawContent = rawContent,
            paragraphs = paragraphs,
        )
    }

    fun parseApiNovelPage(elem: JsonElement, pageNumber: Int? = 1): JmNovelPage {
        fun normalize(arr: JsonArray): List<JmAlbumSummary> =
            parseApiSummaryList(arr).map { item ->
                item.copy(
                    name = unescapeHtmlEntities(item.name).trim(),
                    author = unescapeHtmlEntities(item.author).trim(),
                )
            }
        return when (elem) {
            is JsonArray -> {
                val items = normalize(elem)
                JmNovelPage(
                    items = items,
                    total = items.size,
                    pageNumber = pageNumber,
                )
            }
            is JsonObject -> {
                val listArr = (elem["list"] as? JsonArray)
                    ?: (elem["content"] as? JsonArray)
                    ?: JsonArray(emptyList())
                val items = normalize(listArr)
                val total = elem.intOrNull("total") ?: items.size
                JmNovelPage(
                    items = items,
                    total = total,
                    pageNumber = pageNumber,
                )
            }
            else -> JmNovelPage(items = emptyList(), total = 0, pageNumber = pageNumber)
        }
    }

    fun splitHtmlParagraphs(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val matches = patternHtmlParagraph.findAll(html).toList()
        if (matches.isEmpty()) {
            return htmlToPlainText(html)
                .lines()
                .map { it.replace('\u00A0', ' ').trim() }
                .filter { it.isNotEmpty() }
        }
        val result = ArrayList<String>(matches.size)
        var cursor = 0
        for (m in matches) {
            if (m.range.first > cursor) {
                htmlToPlainText(html.substring(cursor, m.range.first))
                    .lines()
                    .map { it.replace('\u00A0', ' ').trim() }
                    .filterTo(result) { it.isNotEmpty() }
            }
            val cleaned = htmlToPlainText(m.groupValues[1])
                .lines()
                .joinToString("\n") { it.replace('\u00A0', ' ').trim() }
                .trim()
            if (cleaned.isNotEmpty()) {
                result.add(cleaned)
            }
            cursor = m.range.last + 1
        }
        if (cursor < html.length) {
            htmlToPlainText(html.substring(cursor))
                .lines()
                .map { it.replace('\u00A0', ' ').trim() }
                .filterTo(result) { it.isNotEmpty() }
        }
        return result
    }

    internal fun parseHtmlAlbumCards(html: String): List<JmAlbumSummary> {
        val marker = """<div class="thumb-overlay-albums">"""
        val positions = ArrayList<Int>()
        var pos = html.indexOf(marker)
        while (pos >= 0) {
            positions.add(pos)
            pos = html.indexOf(marker, pos + marker.length)
        }
        if (positions.isEmpty()) return emptyList()

        val result = ArrayList<JmAlbumSummary>(positions.size)
        for (i in positions.indices) {
            val start = positions[i]
            val end = if (i + 1 < positions.size) positions[i + 1] else html.length
            val card = html.substring(start, end)
            val id = patternCardAlbumLink.find(card)?.groupValues?.get(1) ?: continue
            val image = patternCardImageAttr.find(card)?.groupValues?.get(1).orEmpty()
            val videoTitle = patternCardVideoTitle.find(card)?.groupValues?.get(1)
            val titleAttr = patternCardTitleAttr.find(card)?.groupValues?.get(1)
            val name = unescapeHtmlEntities((videoTitle ?: titleAttr).orEmpty()).trim()
            val likes = patternCardLikes.find(card)?.groupValues?.get(1)?.trim()
            val authorBlock = patternCardAuthorBlock.find(card)?.groupValues?.get(1).orEmpty()
            val authors = patternSearchTags.findAll(authorBlock)
                .map { unescapeHtmlEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(", ")
            val hasUpdateBadge = patternCardUpdateBadge.containsMatchIn(card)
            result.add(
                JmAlbumSummary(
                    id = id,
                    name = name,
                    author = authors,
                    image = image,
                    likes = likes,
                    hasUpdateBadge = hasUpdateBadge,
                )
            )
        }
        return result
    }

    private fun inferSectionMetadata(moreHref: String?): Triple<String, String, String?> {
        if (moreHref.isNullOrBlank()) return Triple("", "promote", null)
        return when {
            moreHref.startsWith("/serialization/") -> {
                val day = moreHref.substringAfter("/serialization/").substringBefore('?')
                Triple("26", "serialization", day)
            }
            moreHref.startsWith("/promotes/") -> {
                val id = moreHref.substringAfter("/promotes/").substringBefore('?')
                Triple(id, "promote", null)
            }
            moreHref.startsWith("/albums?") -> Triple("latest", "latest", null)
            moreHref.startsWith("/albums/") -> {
                val slug = moreHref.substringAfter("/albums/").substringBefore('?')
                Triple(slug, "category_id", slug)
            }
            moreHref.startsWith("/search/") -> Triple("search", "search", null)
            else -> Triple("", "promote", null)
        }
    }

    // ==================== Pure-Kotlin HTML Text & Comment Parsers ====================

    fun htmlToPlainText(html: String): String {
        if (html.isEmpty()) return ""
        val out = StringBuilder(html.length)
        var i = 0
        while (i < html.length) {
            if (html[i] == '<') {
                val close = html.indexOf('>', i + 1)
                if (close == -1) {
                    out.append(html.substring(i))
                    break
                }
                val tagContent = html.substring(i + 1, close).trim()
                val tagName = tagContent.trimStart('/').takeWhile { !it.isWhitespace() && it != '/' }.lowercase()
                if (!tagContent.startsWith('/') && tagName == "br") {
                    out.append('\n')
                }
                i = close + 1
            } else {
                val nextTag = html.indexOf('<', i)
                val chunk = if (nextTag == -1) html.substring(i) else html.substring(i, nextTag)
                out.append(unescapeHtmlEntities(chunk))
                i = if (nextTag == -1) html.length else nextTag
            }
        }
        return out.toString()
    }

    fun parseHtmlComments(html: String): List<JmComment> {
        if (html.isBlank()) return emptyList()
        return HtmlCommentStateParser().parse(html)
    }

    private class HtmlCommentStateParser {
        private val voidElements = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr",
        )

        private data class Frame(
            val tag: String,
            val classes: Set<String>,
            val isCommentRoot: Boolean,
        )

        private class MutableComment(
            val cid: String,
            var aid: String? = null,
            var uid: String? = null,
            val parentCid: String? = null,
            var username: String? = null,
            var isSpoiler: Boolean = false,
            val contentParts: StringBuilder = StringBuilder(),
            val nicknameParts: StringBuilder = StringBuilder(),
            val addtimeParts: StringBuilder = StringBuilder(),
            val replies: MutableList<JmComment> = ArrayList(),
        ) {
            fun toComment(): JmComment = JmComment(
                commentId = cid,
                albumId = aid,
                userId = uid,
                parentCommentId = parentCid,
                content = contentParts.toString().trim(),
                username = username,
                nickname = nicknameParts.toString().trim(),
                isSpoiler = isSpoiler,
                createdAt = addtimeParts.toString().trim(),
                likes = null,
                replies = replies.toList(),
            )
        }

        private val stack = ArrayList<Frame>()
        private val commentStack = ArrayList<MutableComment>()
        private val rootComments = ArrayList<JmComment>()

        fun parse(html: String): List<JmComment> {
            var i = 0
            while (i < html.length) {
                if (html[i] == '<') {
                    if (html.startsWith("<!--", i)) {
                        val endComment = html.indexOf("-->", i + 4)
                        i = if (endComment == -1) html.length else endComment + 3
                        continue
                    }
                    val close = findTagEnd(html, i + 1)
                    if (close == -1) {
                        handleData(html.substring(i))
                        break
                    }
                    val rawTag = html.substring(i + 1, close).trim()
                    if (rawTag.startsWith("!") || rawTag.startsWith("?")) {
                        i = close + 1
                        continue
                    }
                    if (rawTag.startsWith("/")) {
                        val tagName = rawTag.substring(1).trim().takeWhile { !it.isWhitespace() }.lowercase()
                        handleEndTag(tagName)
                    } else {
                        val selfClosing = rawTag.endsWith("/")
                        val body = if (selfClosing) rawTag.dropLast(1).trim() else rawTag
                        val (tagName, attrs) = parseStartTag(body)
                        handleStartTag(tagName, attrs, selfClosing)
                    }
                    i = close + 1
                } else {
                    val nextTag = html.indexOf('<', i)
                    val chunk = if (nextTag == -1) html.substring(i) else html.substring(i, nextTag)
                    handleData(chunk)
                    i = if (nextTag == -1) html.length else nextTag
                }
            }
            while (commentStack.isNotEmpty()) {
                finishComment()
            }
            return rootComments
        }

        private fun findTagEnd(html: String, start: Int): Int {
            var quote: Char? = null
            var i = start
            while (i < html.length) {
                val c = html[i]
                if (quote != null) {
                    if (c == quote) quote = null
                } else {
                    if (c == '"' || c == '\'') quote = c
                    else if (c == '>') return i
                }
                i++
            }
            return -1
        }

        private fun parseStartTag(raw: String): Pair<String, Map<String, String>> {
            val len = raw.length
            var idx = 0
            while (idx < len && !raw[idx].isWhitespace()) idx++
            val tagName = raw.substring(0, idx).lowercase()
            val attrs = LinkedHashMap<String, String>()
            while (idx < len) {
                while (idx < len && raw[idx].isWhitespace()) idx++
                if (idx >= len) break
                val nameStart = idx
                while (idx < len && raw[idx] != '=' && !raw[idx].isWhitespace()) idx++
                val attrName = raw.substring(nameStart, idx).lowercase()
                while (idx < len && raw[idx].isWhitespace()) idx++
                if (idx < len && raw[idx] == '=') {
                    idx++
                    while (idx < len && raw[idx].isWhitespace()) idx++
                    val attrValue = if (idx < len && (raw[idx] == '"' || raw[idx] == '\'')) {
                        val q = raw[idx++]
                        val valStart = idx
                        while (idx < len && raw[idx] != q) idx++
                        val v = raw.substring(valStart, idx)
                        if (idx < len) idx++
                        unescapeHtmlEntities(v)
                    } else {
                        val valStart = idx
                        while (idx < len && !raw[idx].isWhitespace()) idx++
                        unescapeHtmlEntities(raw.substring(valStart, idx))
                    }
                    attrs[attrName] = attrValue
                } else if (attrName.isNotEmpty()) {
                    attrs[attrName] = ""
                }
            }
            return tagName to attrs
        }

        private fun insideClass(className: String): Boolean {
            for (idx in stack.lastIndex downTo 0) {
                val frame = stack[idx]
                if (className in frame.classes) return true
                if (frame.isCommentRoot) return false
            }
            return false
        }

        private fun handleStartTag(tag: String, attrs: Map<String, String>, selfClosing: Boolean) {
            val classes = (attrs["class"] ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
            val isRoot = "timeline" in classes && attrs.containsKey("data-cid")
            stack.add(Frame(tag, classes, isRoot))

            if (isRoot) {
                val parent = commentStack.lastOrNull()
                val cid = (attrs["data-cid"] ?: "").trim('{', '}')
                val uid = attrs["data-userid"]?.takeIf { it.isNotEmpty() }
                commentStack.add(
                    MutableComment(
                        cid = cid,
                        uid = uid,
                        parentCid = parent?.cid,
                    )
                )
            }

            if (commentStack.isEmpty()) {
                if (selfClosing || tag in voidElements) stack.removeAt(stack.lastIndex)
                return
            }

            val comment = commentStack.last()
            if ("disclose" in classes) {
                comment.isSpoiler = true
            }
            if (tag == "br" && insideClass("timeline-content")) {
                comment.contentParts.append('\n')
            }
            if (tag == "a") {
                val path = extractUrlPath(attrs["href"].orEmpty())
                if (insideClass("timeline-left") && "/user/" in path) {
                    val rawUser = path.substringAfter("/user/").substringBefore('/')
                    comment.username = urlDecodeSafe(rawUser)
                }
                if (insideClass("timeline-ft")) {
                    when {
                        "/photo/" in path -> comment.aid = path.substringAfter("/photo/").substringBefore('/')
                        "/album/" in path -> comment.aid = path.substringAfter("/album/").substringBefore('/')
                    }
                }
            }
            if (tag == "img") {
                val path = extractUrlPath(attrs["src"].orEmpty())
                if (insideClass("timeline-left") && "/media/users/" in path) {
                    val explicitUid = attrs["data-userid"]
                    if (!explicitUid.isNullOrEmpty()) {
                        comment.uid = explicitUid
                    }
                    val filename = path.substringAfter("/media/users/").substringBefore('/')
                    val userId = filename.substringBeforeLast('.')
                    if (comment.uid == null && userId.isNotEmpty() && userId.all { it.isDigit() }) {
                        comment.uid = userId
                    }
                }
            }

            if (selfClosing || tag in voidElements) {
                handleEndTag(tag)
            }
        }

        private fun handleEndTag(tag: String) {
            for (idx in stack.lastIndex downTo 0) {
                if (stack[idx].tag != tag) continue
                val closing = stack.subList(idx, stack.size).toList()
                stack.subList(idx, stack.size).clear()
                for (frame in closing.asReversed()) {
                    if (frame.isCommentRoot) {
                        finishComment()
                    }
                }
                return
            }
        }

        private fun finishComment() {
            val finished = commentStack.removeAt(commentStack.lastIndex).toComment()
            if (commentStack.isNotEmpty()) {
                commentStack.last().replies.add(finished)
            } else {
                rootComments.add(finished)
            }
        }

        private fun handleData(raw: String) {
            if (commentStack.isEmpty()) return
            val text = unescapeHtmlEntities(raw)
            val comment = commentStack.last()
            if (insideClass("timeline-username")) comment.nicknameParts.append(text)
            if (insideClass("timeline-date")) comment.addtimeParts.append(text)
            if (insideClass("timeline-content")) comment.contentParts.append(text)
        }

        private fun extractUrlPath(rawUrl: String): String {
            if (rawUrl.isEmpty()) return ""
            return try {
                URI(rawUrl).path ?: rawUrl.substringBefore('?')
            } catch (_: Exception) {
                rawUrl.substringBefore('?').substringBefore('#')
            }
        }

        private fun urlDecodeSafe(value: String): String = try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    // ==================== Private Helpers ====================

    private fun normalizeEpisodes(
        raw: List<JmEpisode>,
        albumId: String,
        albumName: String,
    ): List<JmEpisode> {
        if (raw.isEmpty()) {
            return listOf(JmEpisode(photoId = albumId, sort = 1, title = albumName))
        }
        val sorted = raw.sortedBy { it.sort }
        val result = ArrayList<JmEpisode>(sorted.size)
        for (ep in sorted) {
            if (result.isEmpty() || result.last().sort != ep.sort) {
                result.add(ep)
            }
        }
        return result
    }

    private fun requireMatch(html: String, pattern: Regex, fieldName: String): String =
        pattern.find(html)?.groupValues?.get(1)
            ?: throw JmParseException(
                message = "文本没有匹配上字段：'$fieldName', pattern=[${pattern.pattern}]",
                pattern = pattern.pattern,
                rawText = html,
            )

    private fun matchBlockLinks(html: String, blockPattern: Regex, fieldName: String): List<String> {
        val block = blockPattern.find(html)?.value
            ?: throw JmParseException(
                message = "文本没有匹配上字段：'$fieldName', pattern=[${blockPattern.pattern}]",
                pattern = blockPattern.pattern,
                rawText = html,
            )
        return patternTagA.findAll(block).map { it.groupValues[1] }.toList()
    }

    private fun formatDateYmd(epochSeconds: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(epochSeconds * 1000L))
    }

    private fun decodeUnicodeEscapes(input: String): String {
        val regex = Regex("""\\u([0-9a-fA-F]{4})""")
        return regex.replace(input) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
    }

    private val patternHtmlEntity = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z][a-zA-Z0-9]*);""")

    private fun unescapeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        return patternHtmlEntity.replace(input) { match ->
            val token = match.groupValues[1]
            when {
                token.startsWith("#x", ignoreCase = true) -> {
                    token.substring(2).toIntOrNull(16)?.let(JmHtmlEntities::decodeNumeric) ?: match.value
                }
                token.startsWith('#') -> {
                    token.substring(1).toIntOrNull()?.let(JmHtmlEntities::decodeNumeric) ?: match.value
                }
                else -> JmHtmlEntities.lookupNamed(token) ?: match.value
            }
        }
    }

    private fun JsonElement.jsonPrimitiveContentOrNull(): String? =
        (this as? JsonPrimitive)?.takeUnless { this is JsonNull }?.contentOrNull

    private fun JsonObject.str(key: String, default: String = ""): String =
        strOrNull(key) ?: default

    private fun JsonObject.strOrNull(key: String): String? =
        this[key]?.jsonPrimitiveContentOrNull()

    private fun JsonObject.int(key: String, default: Int = 0): Int =
        intOrNull(key) ?: default

    private fun JsonObject.intOrNull(key: String): Int? =
        this[key]?.let { it as? JsonPrimitive }?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    private fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
        boolOrNull(key) ?: default

    private fun JsonObject.boolOrNull(key: String): Boolean? =
        this[key]?.let { it as? JsonPrimitive }?.let {
            it.booleanOrNull ?: when (it.contentOrNull?.lowercase()) {
                "1", "true" -> true
                "0", "false" -> false
                else -> null
            }
        }

    private fun JsonObject.strList(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { it.jsonPrimitiveContentOrNull() } ?: emptyList()
}
