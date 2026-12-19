package com.justmcomic.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.encoding.Base64

class JmTextParserTest {

    @Test
    fun `parseToJmId extracts numeric ids from strings and urls`() {
        assertEquals("412038", JmTextParser.parseToJmId("412038"))
        assertEquals("412038", JmTextParser.parseToJmId("JM412038"))
        assertEquals("412038", JmTextParser.parseToJmId("jm412038"))
        assertEquals("412038", JmTextParser.parseToJmId("https://18comic.vip/album/412038/"))
        assertEquals("412038", JmTextParser.parseToJmId("https://18comic.vip/photo/412038"))
        assertEquals("412038", JmTextParser.parseToJmId("https://18comic.vip/album/?id=412038"))
    }

    @Test
    fun `tokenizeTitle and parseOrigAlbumName extract original title`() {
        val title = "繞道#2 [暴碧漢化組] [えーすけ（123）] よりみち#2 (COMIC 快樂天 2024年1月號) [中國翻譯] [DL版]"
        val tokens = JmTextParser.tokenizeTitle(title)
        assertEquals(
            listOf(
                "繞道#2",
                "[暴碧漢化組]",
                "[えーすけ（123）]",
                "よりみち#2",
                "(COMIC 快樂天 2024年1月號)",
                "[中國翻譯]",
                "[DL版]",
            ),
            tokens,
        )
        assertEquals("繞道#2", JmTextParser.parseOrigAlbumName(title))

        val prefixed = "[漢化組] 喂我吃吧 老師! (ブルーアーカイブ) [無修正]"
        assertEquals("喂我吃吧 老師!", JmTextParser.parseOrigAlbumName(prefixed))
    }

    @Test
    fun `parseApiAlbum and parseApiPhoto adapt json accurately`() {
        val albumJson = JmTextParser.tryParseJsonObject(
            """
            {
              "id": 123,
              "name": " [測試] 本子標題 ",
              "author": ["AREA188"],
              "images": ["00001.webp"],
              "description": null,
              "total_views": "41314",
              "likes": "918",
              "total_photos": 24,
              "addtime": "1700000000",
              "series": [],
              "series_id": "0",
              "comment_total": "5",
              "tags": ["全彩", "中文"],
              "works": [],
              "actors": [],
              "related_list": [
                {"id": "333718", "author": "been", "description": "", "name": "related", "image": ""}
              ],
              "liked": false,
              "is_favorite": true
            }
            """.trimIndent()
        )
        val album = JmTextParser.parseApiAlbum(albumJson)
        assertEquals("123", album.albumId)
        assertEquals("AREA188", album.author)
        assertEquals(24, album.pageCount)
        assertEquals(5, album.commentCount)
        assertTrue(album.isFavorite)
        assertFalse(album.liked)
        assertEquals(1, album.episodeList.size)
        assertEquals("123", album.episodeList[0].photoId)
        assertEquals(1, album.relatedList.size)

        val photoJson = JmTextParser.tryParseJsonObject(
            """
            {
              "id": 413446,
              "series": [
                {"id": "413445", "name": "第1話", "sort": "1"},
                {"id": "413446", "name": "第2話", "sort": "2"}
              ],
              "tags": "慾望 調教",
              "name": "第2話",
              "images": ["00001.webp", "00002.webp"],
              "series_id": "400222"
            }
            """.trimIndent()
        )
        val photo = JmTextParser.parseApiPhoto(photoJson, "cdn-msp.example.com")
        assertEquals("413446", photo.photoId)
        assertEquals(2, photo.sort)
        assertEquals("400222", photo.albumId)
        assertEquals(listOf("慾望", "調教"), photo.tags)
        assertEquals("https://cdn-msp.example.com/media/photos/413446/00001.webp", photo.getImageDetail(0).downloadUrl)
    }

    @Test
    fun `parseApiCommentPage decodes html content and nested replies`() {
        val commentJson = JmTextParser.tryParseJsonObject(
            """
            {
              "total": "12",
              "list": [
                {
                  "CID": "1001",
                  "AID": "450000",
                  "UID": "99",
                  "parent_CID": "0",
                  "content": "第一行<br>第二行 &amp; 測試",
                  "username": "user1",
                  "nickname": "暱稱1",
                  "spoiler": "2",
                  "addtime": "2026-01-01",
                  "likes": "3",
                  "replys": [
                    {
                      "CID": "1002",
                      "AID": "450000",
                      "UID": "100",
                      "parent_CID": "1001",
                      "content": "回覆內容",
                      "username": "user2",
                      "nickname": "暱稱2",
                      "spoiler": "0",
                      "addtime": "2026-01-02",
                      "replys": []
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val page = JmTextParser.parseApiCommentPage(commentJson, pageNumber = 1)
        assertEquals(12, page.total)
        assertEquals(2, page.pageCount)
        assertEquals(2, page.totalCommentCount)
        assertEquals(1, page.comments.size)
        val top = page.comments[0]
        assertNull(top.parentCommentId)
        assertTrue(top.isSpoiler)
        assertEquals("第一行\n第二行 & 測試", top.content)
        assertEquals(3, top.likes)
        assertEquals("1001", top.replies[0].parentCommentId)
    }

    @Test
    fun `parseHtmlComments parses nested timeline comments and metadata`() {
        val html = """
            <div class="timeline" data-cid="{2001}">
              <div class="timeline-left">
                <a href="/user/alice%20chan"><img src="/media/users/888.jpg" /></a>
              </div>
              <div class="timeline-right">
                <div class="timeline-username">Alice</div>
                <div class="timeline-date">2026-05-01</div>
                <div class="timeline-content disclose">劇透第一行<br/>第二行</div>
                <div class="timeline-ft"><a href="/album/555666/demo">link</a></div>
                <div class="timeline" data-cid="2002" data-userid="777">
                  <div class="timeline-left"><a href="/user/bob"></a></div>
                  <div class="timeline-username">Bob</div>
                  <div class="timeline-date">2026-05-02</div>
                  <div class="timeline-content">Hello &lt;world&gt;</div>
                </div>
              </div>
            </div>
        """.trimIndent()

        val comments = JmTextParser.parseHtmlComments(html)
        assertEquals(1, comments.size)
        val parent = comments[0]
        assertEquals("2001", parent.commentId)
        assertEquals("888", parent.userId)
        assertEquals("alice chan", parent.username)
        assertEquals("Alice", parent.nickname)
        assertEquals("555666", parent.albumId)
        assertTrue(parent.isSpoiler)
        assertEquals("劇透第一行\n第二行", parent.content)

        assertEquals(1, parent.replies.size)
        val reply = parent.replies[0]
        assertEquals("2002", reply.commentId)
        assertEquals("2001", reply.parentCommentId)
        assertEquals("777", reply.userId)
        assertEquals("bob", reply.username)
        assertEquals("Hello <world>", reply.content)
    }

    @Test
    fun `parseHtmlAlbum decodes base64DecodeUtf8 wrapper`() {
        val innerHtml = """
            <span class="number">番號：JM450000</span>
            <script>var scramble_id = 220980;</script>
            <h1 id="book-name">測試本子</h1>
            <h2>敘述：測試簡介</h2>
            <span class="pagecount">頁數:12</span>
            <span>上架日期 : 2026-01-01</span>
            <span>更新日期 : 2026-01-02</span>
            <span itemprop="author" data-type="works"><a href="#">原作</a></span>
            <span itemprop="author" data-type="actor"><a href="#">角色</a></span>
            <span itemprop="genre" data-type="tags"><a href="#">中文</a></span>
            <span itemprop="author" data-type="author"><a href="#">作者A</a></span>
            <span id="albim_likes_450000">100</span>
            <span>500</span>
            <span>次觀看</span>
            <div class="badge" id="total_video_comments">7</div>
        """.trimIndent()
        val wrapped = """<script>const html = base64DecodeUtf8("${Base64.encode(innerHtml.toByteArray())}")</script>"""

        val album = JmTextParser.parseHtmlAlbum(wrapped)
        assertEquals("450000", album.albumId)
        assertEquals("220980", album.scrambleId)
        assertEquals("測試本子", album.name)
        assertEquals("測試簡介", album.description)
        assertEquals(12, album.pageCount)
        assertEquals(listOf("作者A"), album.authors)
        assertEquals(7, album.commentCount)
    }

    @Test
    fun `parseAjaxAlertMsg and parseHtmlFavoriteToastr handle server responses`() {
        val raw = """<div class="alert"><button>×</button>\u6210\u529f<\/div>"""
        assertEquals("成功", JmTextParser.parseAjaxAlertMsg(raw))

        val toastrErr = """<script>toastr['error']("資料夾不為空")</script>"""
        assertEquals("資料夾不為空" to false, JmTextParser.parseHtmlFavoriteToastr(toastrErr))

        val toastrOk = """<script>toastr['success']("Welcome Alice")</script><script>toastr['success']("已新增")</script>"""
        assertEquals(null to true, JmTextParser.parseHtmlFavoriteToastr(toastrOk))
    }

    @Test
    fun `parseApiPromoteSections and parseApiPromoteListPage parse home and list payloads`() {
        val promoteElem = JmTextParser.json.parseToJsonElement(
            """
            [
              {
                "id": "26",
                "title": "周六連載更新",
                "type": "promote",
                "slug": "",
                "content": [
                  {
                    "id": "1492091",
                    "name": "意外成為頂級明星",
                    "author": "HONGDAN",
                    "update_at": 1797063018,
                    "category": {"id": "1", "title": "韓漫"},
                    "liked": true,
                    "is_favorite": false
                  }
                ]
              },
              {
                "id": "29",
                "title": "推薦本本",
                "type": "promote",
                "content": []
              }
            ]
            """.trimIndent()
        )
        val sections = JmTextParser.parseApiPromoteSections(promoteElem)
        assertEquals(2, sections.size)
        assertEquals("26", sections[0].id)
        assertEquals("1492091", sections[0].items[0].id)
        assertEquals(1797063018L, sections[0].items[0].updateAt)
        assertTrue(sections[0].items[0].liked)

        val listElem = JmTextParser.tryParseJsonObject(
            """
            {
              "total": "61",
              "list": [
                {"id": "100", "name": "Album 1", "author": "Author 1"},
                {"id": "101", "name": "Album 2", "author": "Author 2"}
              ]
            }
            """.trimIndent()
        )
        val listPage = JmTextParser.parseApiPromoteListPage(listElem, pageNumber = 0)
        assertEquals(61, listPage.total)
        assertEquals(3, listPage.pageCount)
        assertEquals(2, listPage.items.size)
    }

    @Test
    fun `parseHtmlHomePage and parseHtmlVoteAlbumResult match saved web structure`() {
        val html = """
            <div class="tag-hot tag-block">
              <a href="/search/photos?search_query=高跟鞋">高跟鞋</a>
              <a href="/search/photos?search_query=無修正">無修正</a>
            </div>
            <div class="row">
              <div class="pull-left">
                <h4 class="talk-title"><span>周六連載更新</span></h4>
              </div>
              <div class="pull-right m-t-10">
                <a class="talk-more-btn" href="/serialization/6">看更多</a>
              </div>
            </div>
            <div class="row m-b-10">
              <div class="thumb-overlay-albums">
                <a href="/album/1492091/意外成為頂級明星">
                  <img src="/media/albums/blank.jpg" data-src="http://cdn.example/1492091_3x4.jpg" title="意外成為頂級明星" />
                </a>
                <div class="label-loveicon"><a href="#" id="love_likes_1492091"><span id="albim_likes_1492091" class="text-white">1K</span></a></div>
                <div class="label-latest"><div class="label-sub">更新</div></div>
              </div>
              <span class="video-title title-truncate-index m-t-5">意外成為頂級明星</span>
              <div class="title-truncate-index hidden-xs">
                <a href="/search/photos?search_query=HONGDAN&main_tag=2">HONGDAN</a>,
                <a href="/search/photos?search_query=achiulsoft&main_tag=2">achiulsoft</a>
              </div>
            </div>
            <div class="row">
              <div class="pull-left"><h4 class="talk-title"><span>禁漫書庫</span></h4></div>
              <div class="pull-right"><a class="talk-more-btn" href="/blog_library">看更多</a></div>
            </div>
            <div><a href="/blog/1225">文章</a></div>
        """.trimIndent()

        val home = JmTextParser.parseHtmlHomePage(html)
        assertEquals(listOf("高跟鞋", "無修正"), home.hotTags)
        assertEquals(1, home.sections.size)
        val sec = home.sections[0]
        assertEquals("26", sec.id)
        assertEquals("serialization", sec.type)
        assertEquals("6", sec.slug)
        assertEquals(1, sec.items.size)
        val item = sec.items[0]
        assertEquals("1492091", item.id)
        assertEquals("意外成為頂級明星", item.name)
        assertEquals("HONGDAN, achiulsoft", item.author)
        assertEquals("1K", item.likes)
        assertTrue(item.hasUpdateBadge)

        val voteJson = JmTextParser.tryParseJsonObject(
            """{"msg":"\u8a55\u50f9\u6210\u529f !","likes":null,"debug":"","construct":"<span id=\"albim_likes\" class=\"text-white\"><\/span>"}"""
        )
        val likeResult = JmTextParser.parseHtmlVoteAlbumResult(voteJson)
        assertTrue(likeResult.success)
        assertEquals("評價成功 !", likeResult.message)
        assertNull(likeResult.likes)
    }

    @Test
    fun `parseApiWeekInfo and parseApiWeekPage filter invalid types and parse albums`() {
        val infoJson = JmTextParser.tryParseJsonObject(
            """
            {
              "categories": [
                {"id": "270", "title": "第270期", "time": "2026-12-12"},
                {"id": "269", "title": "第269期", "time": "2026-12-05"}
              ],
              "type": [
                {"id": "manga", "title": "日漫"},
                {"id": "hanman", "title": ""},
                {"id": "another", "title": "其他"}
              ]
            }
            """.trimIndent()
        )
        val info = JmTextParser.parseApiWeekInfo(infoJson)
        assertEquals(2, info.categories.size)
        assertEquals("270", info.categories[0].id)
        assertEquals("第270期", info.categories[0].title)
        assertEquals("2026-12-12", info.categories[0].time)
        assertEquals(listOf("manga", "another"), info.types.map { it.id })

        val pageJson = JmTextParser.tryParseJsonObject(
            """
            {
              "total": 42,
              "list": [
                {"id": "600001", "name": "每週精選1", "author": "Author1", "image": ""}
              ]
            }
            """.trimIndent()
        )
        val page = JmTextParser.parseApiWeekPage(pageJson, page = 1)
        assertEquals(42, page.total)
        assertEquals(1, page.items.size)
        assertEquals("600001", page.items[0].id)
    }

    @Test
    fun `parseHtmlWeekInfo and parseHtmlWeekPage extract weekly options and cards`() {
        val html = """
            <ul>
              <li class="week-time-item active">
                <a href="/week/270?type=manga">
                  <p class="week-title">第270期</p>
                  <p class="week-time">2026-12-12</p>
                </a>
              </li>
              <li class="week-time-item">
                <a href="/week/269?type=manga">
                  <p class="week-title">第269期</p>
                  <p class="week-time">2026-12-05</p>
                </a>
              </li>
            </ul>
            <ul class="nav-pills">
              <li class="active"><a href="/week/270?type=manga">日漫</a></li>
              <li><a href="/week/270?type=another">其他</a></li>
            </ul>
            <div class="video-text-block">
              <div class="thumb-overlay">
                <a href="/album/600002/weekly">
                  <img data-src="https://cdn.test/600002.jpg" />
                </a>
              </div>
              <span class="video-title">每週精選2</span>
              <div class="title-truncate"><a href="/search/photos?search_query=Author2">Author2</a></div>
            </div>
        """.trimIndent()

        val info = JmTextParser.parseHtmlWeekInfo(html)
        assertEquals(2, info.categories.size)
        assertEquals("270", info.categories[0].id)
        assertEquals("第270期", info.categories[0].title)
        assertEquals(listOf("manga", "another"), info.types.map { it.id })

        val page = JmTextParser.parseHtmlWeekPage(html)
        assertEquals(1, page.items.size)
        assertEquals("600002", page.items[0].id)
        assertEquals("每週精選2", page.items[0].name)
        assertEquals("Author2", page.items[0].author)
    }

    @Test
    fun `parseApiTrackingPage and parseHtmlTrackingPage extract tracking lists and total`() {
        val apiJson = JmTextParser.tryParseJsonObject(
            """
            {
              "totalCnt": "25",
              "item": [
                {"id": "511111", "name": "追更本子", "author": "Tracker", "update_at": "2026-12-10"}
              ]
            }
            """.trimIndent()
        )
        val apiPage = JmTextParser.parseApiTrackingPage(apiJson, page = 1)
        assertEquals(25, apiPage.total)
        assertEquals(1, apiPage.items.size)
        assertEquals("511111", apiPage.items[0].id)

        val html = """
            <div>總數 : 25</div>
            <form id="watch_form">
              <div class="row">
                <a href="/album/522222/tracked"><img data-src="https://cdn.test/522222.jpg" /></a>
                <span class="video-title">HTML追更</span>
                <div class="title-truncate"><a href="/search/photos?search_query=WAuthor">WAuthor</a></div>
              </div>
            </form>
        """.trimIndent()
        val htmlPage = JmTextParser.parseHtmlTrackingPage(html, page = 1)
        assertEquals(25, htmlPage.total)
        assertEquals(1, htmlPage.items.size)
        assertEquals("522222", htmlPage.items[0].id)
    }

    @Test
    fun `parseApiUserProfile, parseHtmlUserProfile, and parseApiFavoriteTags exclude secrets`() {
        val profileJson = JmTextParser.tryParseJsonObject(
            """
            {
              "uid": "9001",
              "username": "alice",
              "email": "a@test.com",
              "level": "7",
              "exp": "1234",
              "password": "secret",
              "password_confirm": "secret",
              "avatar": "https://cdn.test/avatar.png"
            }
            """.trimIndent()
        )
        val apiProfile = JmTextParser.parseApiUserProfile(profileJson)
        assertEquals("9001", apiProfile.userId)
        assertEquals("alice", apiProfile.username)
        assertEquals("7", apiProfile.level)
        assertFalse(apiProfile.fields.containsKey("password"))
        assertFalse(apiProfile.fields.containsKey("password_confirm"))

        val profileHtml = """
            <div class="header-username">bob</div>
            <img class="header-personal-avatar" src="https://cdn.test/bob.png" />
            <div class="user-current-title">Lv.5</div>
            <div class="header-profile-exp">500 / 1000</div>
            <div class="header-profile-row"><label>加入時間</label><span>2024-01-01</span></div>
            <div class="header-profile-row"><label>password</label><span>hidden</span></div>
        """.trimIndent()
        val htmlProfile = JmTextParser.parseHtmlUserProfile(profileHtml)
        assertEquals("bob", htmlProfile.username)
        assertEquals("Lv.5", htmlProfile.level)
        assertEquals("500 / 1000", htmlProfile.exp)
        assertEquals("2024-01-01", htmlProfile.fields["加入時間"])
        assertFalse(htmlProfile.fields.containsKey("password"))

        val tagsJson = JmTextParser.tryParseJsonArray("""["全彩", {"tag": "中文"}, {"name": "純愛"}]""")
        assertEquals(listOf("全彩", "中文", "純愛"), JmTextParser.parseApiFavoriteTags(tagsJson))
    }

    @Test
    fun `parseHtmlSearchPage parses search-pagination-total and parseHtmlAlbum parses related_comics`() {
        val searchHtml = """
            <div class="well well-sm">
              <span class="search-pagination-total">共 1,234 部</span>
            </div>
            <div class="row"></div>
        """.trimIndent()
        val searchPage = JmTextParser.parseHtmlSearchPage(searchHtml)
        assertEquals(1234, searchPage.total)

        val related = JmTextParser.parseHtmlRelatedComics(
            """
            <div id="related_comics">
              <div class="thumb-overlay">
                <a href="/album/700002/rel"><img data-src="https://cdn.test/700002.jpg" /></a>
              </div>
              <span class="video-title">關聯本子</span>
            </div>
            """.trimIndent()
        )
        assertEquals(1, related.size)
        assertEquals("700002", related[0].id)
        assertEquals("關聯本子", related[0].name)
    }

    @Test
    fun `parseApiNovelDetail, parseApiNovelChapter, and promote novels preserve image paths`() {
        val promoteJson = JmTextParser.tryParseJsonArray(
            """
            [
              {
                "id": "50",
                "title": "禁漫小說",
                "type": "novels",
                "slug": "",
                "content": [
                  {"id": "8801", "name": "異世界小說", "author": "NovelWriter", "image": "/media/novels/8801.jpg"}
                ]
              }
            ]
            """.trimIndent()
        )
        val sections = JmTextParser.parseApiPromoteSections(promoteJson)
        assertEquals(1, sections.size)
        assertEquals("novels", sections[0].type)
        assertEquals("/media/novels/8801.jpg", sections[0].items[0].image)

        val novelJson = JmTextParser.tryParseJsonObject(
            """
            {
              "id": "8801",
              "name": "異世界小說",
              "author": "NovelWriter",
              "images": "/media/novels/8801.jpg",
              "description": "<p>第一段<br/>第二段</p>",
              "serial_status": "Ongoing",
              "total_views": "9900",
              "likes": "321",
              "addtime": "1700000000",
              "tags": ["奇幻", "連載"],
              "series": [
                {"id": "1", "NCID": "nc_101", "title": "第一章", "sort": "1", "is_need_buy_nc": "0", "is_buy_ok": "1", "new": false},
                {"id": "2", "NCID": "nc_102", "title": "第二章", "sort": "2", "is_need_buy_nc": "1", "is_buy_ok": "0", "new": true}
              ],
              "related_list": [
                {"id": "8802", "name": "關聯小說", "author": "Other", "image": "/media/novels/8802.jpg"}
              ]
            }
            """.trimIndent()
        )
        val novel = JmTextParser.parseApiNovelDetail(novelJson)
        assertEquals("8801", novel.novelId)
        assertEquals("異世界小說", novel.title)
        assertEquals("NovelWriter", novel.author)
        assertEquals("/media/novels/8801.jpg", novel.coverPath)
        assertEquals("第一段\n第二段", novel.description)
        assertTrue(novel.isOngoing)
        assertEquals(9900L, novel.views)
        assertEquals(321L, novel.likes)
        assertEquals(listOf("奇幻", "連載"), novel.tags)
        assertEquals(2, novel.chapters.size)
        assertEquals("nc_101", novel.chapters[0].ncid)
        assertFalse(novel.chapters[0].needBuy)
        assertTrue(novel.chapters[1].needBuy)
        assertTrue(novel.chapters[1].isNew)
        assertEquals(1, novel.relatedList.size)
        assertEquals("/media/novels/8802.jpg", novel.relatedList[0].image)

        val chapterJson = JmTextParser.tryParseJsonObject(
            """
            {
              "name": "第一章 啟程",
              "content": "<p>勇者出發了。</p><p>天氣晴朗。</p>"
            }
            """.trimIndent()
        )
        val chapter = JmTextParser.parseApiNovelChapter("nc_101", chapterJson)
        assertEquals("nc_101", chapter.ncid)
        assertEquals("第一章 啟程", chapter.title)
        assertEquals(listOf("勇者出發了。", "天氣晴朗。"), chapter.paragraphs)
    }

    @Test
    fun `parseApiNovelChapter and parseApiNovelDetail decode full HTML5 entities and win1252 refs`() {
        val novelJson = JmTextParser.tryParseJsonObject(
            """
            {
              "id": "9901",
              "name": "&ldquo;勇者&rdquo;的&hellip;物語 &amp; 續",
              "author": "A&middot;B",
              "images": "/media/novels/9901.jpg",
              "description": "<p>&emsp;&emsp;&lsquo;測試&rsquo;&mdash;100&deg;C &times; &frac12; &sup2; &hearts; &#147;引用&#148; &#133;</p><p>&nbsp;</p><p>第二行 &copy; 2026</p>",
              "serial_status": "Ongoing",
              "total_views": "10",
              "likes": "2",
              "tags": ["&laquo;奇幻&raquo;"],
              "series": [
                {"id": "1", "NCID": "nc_1", "title": "序章&mdash;&ldquo;開始&rdquo;", "sort": "1"}
              ],
              "related_list": [
                {"id": "9902", "name": "相關&hellip;作", "author": "C&ndash;D", "image": "/media/novels/9902.jpg"}
              ]
            }
            """.trimIndent()
        )
        val novel = JmTextParser.parseApiNovelDetail(novelJson)
        assertEquals("“勇者”的…物語 & 續", novel.title)
        assertEquals("A·B", novel.author)
        assertEquals(
            "‘測試’—100°C × ½ ² ♥ “引用” …\n\n第二行 © 2026",
            novel.description,
        )
        assertEquals(listOf("«奇幻»"), novel.tags)
        assertEquals("序章—“開始”", novel.chapters[0].title)
        assertEquals("相關…作", novel.relatedList[0].name)
        assertEquals("C–D", novel.relatedList[0].author)

        val chapterJson = JmTextParser.tryParseJsonObject(
            """
            {
              "name": "第1章 &ldquo;黎明&rdquo;&hellip;",
              "content": "<p>&nbsp;</p><p>&ldquo;你聽到了嗎&hellip;？&rdquo;&mdash;&mdash;她低聲說。</p><p>&lsquo;沒事&rsquo;，&yen;100 &plusmn; 5 &rarr; OK &amp; &lt;tag&gt; &ensp;&emsp; &bull; &#150; &#151; &#x2665;</p>"
            }
            """.trimIndent()
        )
        val chapter = JmTextParser.parseApiNovelChapter("nc_1", chapterJson)
        assertEquals("第1章 “黎明”…", chapter.title)
        assertEquals(
            listOf(
                "“你聽到了嗎…？”——她低聲說。",
                "‘沒事’，¥100 ± 5 → OK & <tag> \u2002\u2003 • – — ♥",
            ),
            chapter.paragraphs,
        )
    }

    @Test
    fun `htmlToPlainText preserves case-sensitive entities and avoids double decoding`() {
        assertEquals("À à © ©", JmTextParser.htmlToPlainText("&Agrave; &agrave; &copy; &COPY;"))
        assertEquals("&lt;script&gt;", JmTextParser.htmlToPlainText("&amp;lt;script&amp;gt;"))
        assertEquals("unknown &notarealentity;", JmTextParser.htmlToPlainText("unknown &notarealentity;"))
        assertEquals("a\nb", JmTextParser.htmlToPlainText("a<br/>b"))
        assertEquals(listOf("第一段", "裸文本"), JmTextParser.splitHtmlParagraphs("<p>第一段</p>裸文本"))
    }
}
