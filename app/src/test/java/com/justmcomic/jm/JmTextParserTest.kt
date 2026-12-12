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
}
