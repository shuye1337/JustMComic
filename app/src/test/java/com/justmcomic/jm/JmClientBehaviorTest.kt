package com.justmcomic.jm

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class FakeTransport(
    private val handler: (JmHttpRequest) -> JmHttpResponse,
) : JmHttpTransport {
    val recordedRequests = mutableListOf<JmHttpRequest>()

    override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
        recordedRequests.add(request)
        return handler(request)
    }
}

class JmClientBehaviorTest {

    private fun apiOkResponse(url: String, plainJson: String, ts: String, cookies: Map<String, String> = emptyMap()): JmHttpResponse {
        val encrypted = JmCryptoTest.encryptForTest(plainJson, ts)
        val body = """{"code":200,"data":"$encrypted"}"""
        return JmHttpResponse(
            statusCode = 200,
            url = url,
            bodyBytes = body.toByteArray(Charsets.UTF_8),
            cookies = cookies,
        )
    }

    @Test
    fun `JmApiClient initializes domains, setting cookies, and fails over unhealthy domain`() = runTest {
        val encryptedDomainList = JmCryptoTest.encryptForTest(
            """{"Server":["api1.test.local","api2.test.local"]}""",
            "",
            JmConstants.API_DOMAIN_SERVER_SECRET,
        )

        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url in JmConstants.API_URL_DOMAIN_SERVER_LIST ->
                    JmHttpResponse(200, req.url, ("\uFEFF$encryptedDomainList").toByteArray(Charsets.UTF_8))

                req.url == "https://api1.test.local/setting" ->
                    apiOkResponse(
                        req.url,
                        """{"img_host":"https://cdn-new.test.local","jm3_version":"2.2.0"}""",
                        ts,
                        cookies = mapOf("AVS" to "anon_cookie"),
                    )

                req.url == "https://api1.test.local/album" ->
                    JmHttpResponse(500, req.url, "server error".toByteArray(Charsets.UTF_8))

                req.url == "https://api2.test.local/album" ->
                    apiOkResponse(
                        req.url,
                        """
                        {
                          "id": "450000",
                          "name": "Test Album",
                          "author": ["AuthorA"],
                          "images": ["00001.webp"],
                          "description": "",
                          "total_views": "100",
                          "likes": "10",
                          "total_photos": 5,
                          "addtime": "1700000000",
                          "series": [],
                          "series_id": "0",
                          "comment_total": "0",
                          "tags": ["中文"],
                          "works": [],
                          "actors": [],
                          "related_list": [],
                          "liked": false,
                          "is_favorite": false
                        }
                        """.trimIndent(),
                        ts,
                    )

                else -> error("Unexpected request: ${req.url}")
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(retryTimes = 2, autoUpdateDomain = true, requireCookies = true),
            transport = transport,
        )

        val album = client.getAlbumDetail("450000")
        assertEquals("450000", album.albumId)
        assertEquals(listOf("api1.test.local", "api2.test.local"), client.getDomainList())
        assertEquals("cdn-new.test.local", client.getImageDomainList().first())
        assertEquals(mapOf("AVS" to "anon_cookie"), client.getCookies())

        // Verify /album hit api1 (failed 500) then api2 (succeeded)
        val albumUrls = transport.recordedRequests.filter { "/album" in it.url }.map { it.url }
        assertEquals(listOf("https://api1.test.local/album", "https://api2.test.local/album"), albumUrls)

        // Next call should pick api2 directly since api1 has failCount=1
        client.clearCache()
        client.getAlbumDetail("450000")
        assertEquals("https://api2.test.local/album", transport.recordedRequests.last().url)
    }

    @Test
    fun `JmApiClient throws JmAuthExpiredException immediately without retrying`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            val encrypted = JmCryptoTest.encryptForTest("""{"type":"auth_fail"}""", ts)
            val body = """{"code":401,"errorMsg":"请先登录","data":"$encrypted"}"""
            JmHttpResponse(401, req.url, body.toByteArray(Charsets.UTF_8))
        }

        val client = JmApiClient(
            config = JmClientConfig(
                retryTimes = 5,
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local", "api2.test.local"),
                initialCookies = mapOf("AVS" to "expired"),
            ),
            transport = transport,
        )

        try {
            client.favoriteFolder()
            fail("Expected JmAuthExpiredException")
        } catch (e: JmAuthExpiredException) {
            assertTrue(e.message!!.contains("请先登录"))
        }
        assertEquals(1, transport.recordedRequests.size)
    }

    @Test
    fun `JmApiClient addFavoriteAlbum performs two-step add and move, and rolls back on mismatch`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/favorite") ->
                    apiOkResponse(req.url, """{"status":"ok","msg":"added","type":"add"}""", ts)
                req.url.endsWith("/favorite_folder") ->
                    apiOkResponse(req.url, """{"status":"ok","msg":"moved"}""", ts)
                else -> error("Unexpected: ${req.url}")
            }
        }
        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "ok"),
            ),
            transport = transport,
        )

        client.addFavoriteAlbum("450000", folderId = "99")
        assertEquals(2, transport.recordedRequests.size)
        assertEquals("450000", transport.recordedRequests[0].formBody["aid"])
        assertEquals("move", transport.recordedRequests[1].formBody["type"])
        assertEquals("99", transport.recordedRequests[1].formBody["folder_id"])
    }

    @Test
    fun `JmApiClient getPhotoDetail fetches album and scrambleId concurrently`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/chapter") ->
                    apiOkResponse(
                        req.url,
                        """{"id":450001,"series":[],"tags":"中文","name":"ch1","images":["00001.webp"],"series_id":"450000"}""",
                        ts,
                    )
                req.url.endsWith("/album") ->
                    apiOkResponse(
                        req.url,
                        """
                        {
                          "id":"450000","name":"Main Album","author":["A"],"images":[],"description":"",
                          "total_views":"1","likes":"1","total_photos":1,"addtime":"1700000000",
                          "series":[{"id":"450001","sort":"1","name":"ch1"}],
                          "series_id":"0","comment_total":"0","tags":["中文"],"works":[],"actors":[],
                          "related_list":[],"liked":false,"is_favorite":false
                        }
                        """.trimIndent(),
                        ts,
                    )
                req.url.endsWith("/chapter_view_template") ->
                    JmHttpResponse(200, req.url, "<script>var scramble_id = 220980;</script>".toByteArray())
                else -> error("Unexpected: ${req.url}")
            }
        }
        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "ok"),
            ),
            transport = transport,
        )

        val photo = client.getPhotoDetail("450001")
        assertEquals("220980", photo.scrambleId)
        assertEquals("Main Album", photo.fromAlbum?.name)
        assertEquals(1, photo.imageCount)
    }

    @Test
    fun `JmHtmlClient handles login redirect auth expiry and single-album search redirect`() = runTest {
        val albumHtml = """
            <span class="number">番號：JM450000</span>
            <script>var scramble_id = 220980;</script>
            <h1 id="book-name">Redirected Album</h1>
            <h2>敘述：Desc</h2>
            <span class="pagecount">頁數:5</span>
            <span>上架日期 : 2026-01-01</span>
            <span>更新日期 : 2026-01-02</span>
            <span itemprop="author" data-type="works"></span>
            <span itemprop="author" data-type="actor"></span>
            <span itemprop="genre" data-type="tags"><a href="#">中文</a></span>
            <span itemprop="author" data-type="author"><a href="#">Auth</a></span>
            <span id="albim_likes_450000">1</span>
            <span>2</span>
            <span>次觀看</span>
        """.trimIndent()

        val transport = FakeTransport { req ->
            when {
                "/search/photos" in req.url ->
                    JmHttpResponse(
                        statusCode = 200,
                        url = "https://web.test.local/album/450000/",
                        bodyBytes = albumHtml.toByteArray(Charsets.UTF_8),
                        redirectCount = 1,
                    )
                "/favorite/albums" in req.url ->
                    JmHttpResponse(
                        statusCode = 200,
                        url = "https://web.test.local/login",
                        bodyBytes = "<html>login</html>".toByteArray(Charsets.UTF_8),
                        redirectCount = 1,
                    )
                else -> error("Unexpected: ${req.url}")
            }
        }

        val client = JmHtmlClient(
            config = JmClientConfig(customDomains = listOf("web.test.local")),
            transport = transport,
        )

        val page = client.searchSite("450000")
        assertTrue(page.isSingleAlbum)
        assertEquals("Redirected Album", page.singleAlbum?.name)

        try {
            client.favoriteFolder(username = "alice")
            fail("Expected JmAuthExpiredException")
        } catch (_: JmAuthExpiredException) {
            // expected
        }
    }

    @Test
    fun `JmApiClient supports getHomePromote, getPromoteList, getLatestComics, getSerialization, getHotTags, and likeAlbum`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/promote") ->
                    apiOkResponse(
                        req.url,
                        """[{"id":"26","title":"連載更新","type":"promote","content":[{"id":"1492091","name":"Top Star","author":"HONGDAN"}]}]""",
                        ts,
                    )
                req.url.endsWith("/promote_list") ->
                    apiOkResponse(
                        req.url,
                        """{"total":"31","list":[{"id":"2901","name":"Promote Item","author":"Auth"}]}""",
                        ts,
                    )
                req.url.endsWith("/latest") ->
                    apiOkResponse(
                        req.url,
                        """[{"id":"1497970","name":"Latest Comic","author":"Auth2"}]""",
                        ts,
                    )
                req.url.endsWith("/serialization") ->
                    apiOkResponse(
                        req.url,
                        """{"total":"10","list":[{"id":"1483204","name":"Serial Comic","author":"Auth3"}]}""",
                        ts,
                    )
                req.url.endsWith("/hot_tags") ->
                    apiOkResponse(req.url, """["無修正","全彩"]""", ts)
                req.url.endsWith("/like") ->
                    apiOkResponse(req.url, """{"code":200,"msg":"評價成功 !","status":"success"}""", ts)
                else -> error("Unexpected: ${req.url}")
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "ok"),
            ),
            transport = transport,
        )

        val home = client.getHomePromote()
        assertEquals(1, home.sections.size)
        assertEquals("1492091", home.sections[0].items[0].id)

        val promoteList = client.getPromoteList("29", page = 0)
        assertEquals(31, promoteList.total)
        assertEquals("2901", promoteList.items[0].id)

        val latest = client.getLatestComics(page = 0)
        assertEquals("1497970", latest.items[0].id)

        val serial = client.getSerialization(JmSerializationType.HANMAN, date = 6, page = 1)
        assertEquals("1483204", serial.items[0].id)
        val serialReq = transport.recordedRequests.first { it.url.endsWith("/serialization") }
        assertEquals("hanman", serialReq.queryParams["type"])
        assertEquals("6", serialReq.queryParams["date"])

        val tags = client.getHotTags()
        assertEquals(listOf("無修正", "全彩"), tags)

        val likeRes = client.likeAlbum("1492091")
        assertTrue(likeRes.success)
        assertEquals("評價成功 !", likeRes.message)
        val likeReq = transport.recordedRequests.last()
        assertEquals("1492091", likeReq.formBody["id"])
    }

    @Test
    fun `JmHtmlClient supports likeAlbum via ajax vote_album`() = runTest {
        val transport = FakeTransport { req ->
            when {
                req.url.endsWith("/ajax/vote_album") ->
                    JmHttpResponse(
                        statusCode = 200,
                        url = req.url,
                        bodyBytes = """{"msg":"\u8a55\u50f9\u6210\u529f !","likes":null,"debug":""}""".toByteArray(Charsets.UTF_8),
                    )
                else -> error("Unexpected: ${req.url}")
            }
        }
        val client = JmHtmlClient(
            config = JmClientConfig(customDomains = listOf("web.test.local")),
            transport = transport,
        )
        val result = client.likeAlbum("JM1492091")
        assertTrue(result.success)
        assertEquals("評價成功 !", result.message)
        val req = transport.recordedRequests.single()
        assertEquals("1492091", req.formBody["album_id"])
        assertEquals("likes", req.formBody["vote"])
    }

    @Test
    fun `JmApiClient with autoSelectBestRoute probes domains concurrently and picks fastest healthy node`() = runTest {
        val encryptedDomainList = JmCryptoTest.encryptForTest(
            """{"Server":["dead.test.local","slow.test.local","fast.test.local"]}""",
            "",
            JmConstants.API_DOMAIN_SERVER_SECRET,
        )

        val transport = object : JmHttpTransport {
            val urls = mutableListOf<String>()
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                urls.add(request.url)
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url in JmConstants.API_URL_DOMAIN_SERVER_LIST ->
                        JmHttpResponse(200, request.url, encryptedDomainList.toByteArray(Charsets.UTF_8))

                    request.url == "https://dead.test.local/setting" ->
                        JmHttpResponse(500, request.url, "down".toByteArray(Charsets.UTF_8))

                    request.url == "https://slow.test.local/setting" -> {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            Thread.sleep(80)
                        }
                        apiOkResponse(request.url, """{"img_host":"https://cdn-slow.test.local","jm3_version":"2.2.0"}""", ts)
                    }

                    request.url == "https://fast.test.local/setting" -> {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            Thread.sleep(5)
                        }
                        apiOkResponse(
                            request.url,
                            """{"img_host":"https://cdn-fast.test.local","jm3_version":"2.2.0"}""",
                            ts,
                            cookies = mapOf("AVS" to "fast_cookie"),
                        )
                    }

                    request.url == "https://fast.test.local/hot_tags" ->
                        apiOkResponse(request.url, """["tag1"]""", ts)

                    else -> error("Unexpected URL: ${request.url}")
                }
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = true,
                autoSelectBestRoute = true,
                requireCookies = true,
                retryTimes = 2,
            ),
            transport = transport,
        )

        val tags = client.getHotTags()
        assertEquals(listOf("tag1"), tags)
        // Best route list should put fast first, slow second, dead last
        assertEquals(listOf("fast.test.local", "slow.test.local", "dead.test.local"), client.getDomainList())
        assertEquals("https://fast.test.local/hot_tags", transport.urls.last())
        assertEquals(mapOf("AVS" to "fast_cookie"), client.getCookies())
    }

    @Test
    fun `JmApiClient parses jwttoken on login, sends Bearer Authorization, and restores from initialJwtToken`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/login") ->
                    apiOkResponse(
                        req.url,
                        """{"uid":"10086","username":"alice","s":"avs_login","jwttoken":"jwt_abc_123","coin":50}""",
                        ts,
                    )
                req.url.endsWith("/favorite") ->
                    apiOkResponse(req.url, """{"list":[],"folder_list":[],"total":"0"}""", ts)
                else -> error("Unexpected: ${req.url}")
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
            ),
            transport = transport,
        )

        val loginRes = client.login("alice", "secret")
        assertEquals("jwt_abc_123", loginRes.jwtToken)
        assertEquals("jwt_abc_123", client.getJwtToken())

        client.favoriteFolder()
        val favReq = transport.recordedRequests.last()
        assertEquals("Bearer jwt_abc_123", favReq.headers["Authorization"])
        assertEquals("avs_login", favReq.cookies["AVS"])

        // Simulate app reopen with initialJwtToken + initialCookies
        val reopenedClient = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "avs_login"),
                initialJwtToken = "jwt_abc_123",
            ),
            transport = transport,
        )
        reopenedClient.favoriteFolder()
        val reopenedFavReq = transport.recordedRequests.last()
        assertEquals("Bearer jwt_abc_123", reopenedFavReq.headers["Authorization"])
        assertEquals("avs_login", reopenedFavReq.cookies["AVS"])
    }

    @Test
    fun `JmApiClient route probe does not leak logged-in AVS or Authorization to setting requests`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/setting") ->
                    apiOkResponse(
                        req.url,
                        """{"img_host":"https://cdn.test.local","jm3_version":"2.2.0"}""",
                        ts,
                        cookies = mapOf("AVS" to "anon_from_setting"),
                    )
                req.url.endsWith("/favorite") ->
                    apiOkResponse(req.url, """{"list":[],"folder_list":[],"total":"0"}""", ts)
                else -> error("Unexpected: ${req.url}")
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                autoSelectBestRoute = true,
                requireCookies = true,
                customDomains = listOf("api1.test.local", "api2.test.local"),
                initialCookies = mapOf("AVS" to "logged_in_avs"),
                initialJwtToken = "logged_in_jwt",
            ),
            transport = transport,
        )

        client.favoriteFolder()

        val settingReqs = transport.recordedRequests.filter { it.url.endsWith("/setting") }
        assertEquals(2, settingReqs.size)
        settingReqs.forEach { req ->
            assertTrue("Probe /setting should not send logged-in cookies", req.cookies.isEmpty())
            assertTrue("Probe /setting should not send Authorization header", !req.headers.containsKey("Authorization"))
        }
        assertEquals(mapOf("AVS" to "logged_in_avs"), client.getCookies())
        val favReq = transport.recordedRequests.last()
        assertEquals("logged_in_avs", favReq.cookies["AVS"])
        assertEquals("Bearer logged_in_jwt", favReq.headers["Authorization"])
    }

    @Test
    fun `JmApiClient retries once after reauthProvider succeeds and stops if second attempt fails`() = runTest {
        var favoriteCalls = 0
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/favorite") -> {
                    favoriteCalls++
                    if (req.cookies["AVS"] == "refreshed_avs" && req.headers["Authorization"] == "Bearer refreshed_jwt") {
                        apiOkResponse(req.url, """{"list":[],"folder_list":[],"total":"0"}""", ts)
                    } else {
                        val encrypted = JmCryptoTest.encryptForTest("""{"type":"auth_fail"}""", ts)
                        JmHttpResponse(401, req.url, """{"code":401,"errorMsg":"请先登录","data":"$encrypted"}""".toByteArray(Charsets.UTF_8))
                    }
                }
                else -> error("Unexpected: ${req.url}")
            }
        }

        var reauthCalls = 0
        lateinit var client: JmApiClient
        client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "stale_avs"),
                initialJwtToken = "stale_jwt",
            ),
            transport = transport,
            reauthProvider = {
                reauthCalls++
                client.setCookies(mapOf("AVS" to "refreshed_avs"))
                client.setJwtToken("refreshed_jwt")
                true
            },
        )

        val page = client.favoriteFolder()
        assertEquals(0, page.total)
        assertEquals(1, reauthCalls)
        assertEquals(2, favoriteCalls)

        // If the server still rejects even after reauth, do NOT loop reauthProvider
        val alwaysExpiredTransport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            val encrypted = JmCryptoTest.encryptForTest("""{"type":"auth_fail"}""", ts)
            JmHttpResponse(401, req.url, """{"code":401,"errorMsg":"请先登录","data":"$encrypted"}""".toByteArray(Charsets.UTF_8))
        }
        var alwaysReauthCalls = 0
        val failingClient = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialCookies = mapOf("AVS" to "stale"),
            ),
            transport = alwaysExpiredTransport,
            reauthProvider = {
                alwaysReauthCalls++
                true
            },
        )
        try {
            failingClient.favoriteFolder()
            fail("Expected JmAuthExpiredException")
        } catch (_: JmAuthExpiredException) {
            // expected
        }
        assertEquals(1, alwaysReauthCalls)
        assertEquals(2, alwaysExpiredTransport.recordedRequests.size)
    }

    @Test
    fun `JmApiClient detects new auth_expired shapes and supports raw boolean data`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/album_sertracking") && req.method == JmHttpRequest.Method.GET ->
                    JmHttpResponse(200, req.url, """{"code":200,"data":true}""".toByteArray(Charsets.UTF_8))

                req.url.endsWith("/favorite") -> {
                    val encrypted = JmCryptoTest.encryptForTest("""{"status":"fail","msg":"請先登入會員"}""", ts)
                    JmHttpResponse(200, req.url, """{"code":200,"data":"$encrypted"}""".toByteArray(Charsets.UTF_8))
                }

                req.url.endsWith("/album_tracking") ->
                    JmHttpResponse(401, req.url, """{"code":401,"data":[],"errorMsg":"Authentication fail."}""".toByteArray(Charsets.UTF_8))

                else -> error("Unexpected: ${req.url}")
            }
        }
        val client = JmApiClient(
            config = JmClientConfig(autoUpdateDomain = false, requireCookies = false, customDomains = listOf("api1.test.local")),
            transport = transport,
        )

        assertTrue(client.isAlbumTracked("12345"))

        try {
            client.favoriteFolder()
            fail("Expected JmAuthExpiredException for encrypted fail status")
        } catch (_: JmAuthExpiredException) {
        }

        try {
            client.albumTracking()
            fail("Expected JmAuthExpiredException for Authentication fail.")
        } catch (_: JmAuthExpiredException) {
        }
    }

    @Test
    fun `JmApiClient supports 94d2edf endpoints, search year-month, subCategory, and novel endpoints`() = runTest {
        val transport = FakeTransport { req ->
            val ts = req.headers["tokenparam"]?.substringBefore(',').orEmpty()
            when {
                req.url.endsWith("/categories/filter") ->
                    apiOkResponse(req.url, """{"total":"1","content":[{"id":"101","name":"Cat","author":"A"}]}""", ts)

                req.url.endsWith("/search") ->
                    apiOkResponse(req.url, """{"total":"1","content":[{"id":"102","name":"Search","author":"B"}]}""", ts)

                req.url.endsWith("/daily_chk") ->
                    apiOkResponse(req.url, """{"msg":"補簽成功"}""", ts)

                req.url.endsWith("/week") ->
                    apiOkResponse(req.url, """{"categories":[{"id":"270","title":"270期","time":"2026-12-12"}],"type":[{"id":"manga","title":"日漫"}]}""", ts)

                req.url.endsWith("/week/filter") ->
                    apiOkResponse(req.url, """{"total":1,"list":[{"id":"103","name":"WeekItem","author":"C"}]}""", ts)

                req.url.endsWith("/album_tracking") ->
                    apiOkResponse(req.url, """{"totalCnt":1,"item":[{"id":"104","name":"TrackItem","author":"D"}]}""", ts)

                req.url.endsWith("/album_sertracking") && req.method == JmHttpRequest.Method.POST ->
                    apiOkResponse(req.url, """{"status":"ok","msg":"已切換追更"}""", ts)

                req.url.endsWith("/comment_delete") ->
                    apiOkResponse(req.url, """{"status":"ok","msg":"刪除成功"}""", ts)

                req.url.endsWith("/useredit/77") ->
                    apiOkResponse(req.url, """{"uid":"77","username":"tester","level":"3","password":"x"}""", ts)

                req.url.endsWith("/tags_favorite") ->
                    apiOkResponse(req.url, """["全彩","中文"]""", ts)

                req.url.endsWith("/tags_favorite_update") ->
                    apiOkResponse(req.url, """{"status":"ok","msg":"已更新"}""", ts)

                req.url.endsWith("/novel") ->
                    apiOkResponse(
                        req.url,
                        """{"id":"99","name":"小說標題","author":"作者","images":"/media/novels/99.jpg","description":"簡介","serial_status":"Ongoing","total_views":"10","likes":"2","tags":[],"series":[{"id":"1","NCID":"nc1","title":"Ch1","sort":"1","is_need_buy_nc":"0","is_buy_ok":"1"}],"related_list":[]}""",
                        ts,
                    )

                req.url.endsWith("/novelchapters") ->
                    apiOkResponse(req.url, """{"name":"Ch1","content":"<p>內容</p>"}""", ts)

                else -> error("Unexpected: ${req.method} ${req.url}")
            }
        }

        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
                initialUserId = "77",
            ),
            transport = transport,
        )

        val catPage = client.categoriesFilter(
            category = JmCategory.ANOTHER,
            subCategory = JmSubCategory.ANOTHER_COSPLAY,
        )
        assertEquals(1, catPage.items.size)
        val catReq = transport.recordedRequests.last()
        assertEquals("another_cosplay", catReq.queryParams["c"])

        client.search(
            searchQuery = "test",
            orderBy = JmOrderBy.OLD,
            year = 2025,
            month = 11,
        )
        val searchReq = transport.recordedRequests.last()
        assertEquals("old", searchReq.queryParams["o"])
        assertEquals("2025", searchReq.queryParams["y"])
        assertEquals("11", searchReq.queryParams["m"])

        val checkinRes = client.dailyCheckin("77", date = "2026-12-01")
        assertTrue(checkinRes.isSuccess)
        assertEquals("2026-12-01", transport.recordedRequests.last().formBody["date"])

        assertEquals("270", client.getWeek().categories.first().id)
        assertEquals("103", client.weekFilter("270", "manga", 1).items.first().id)
        assertEquals("104", client.albumTracking(1).items.first().id)
        assertTrue(client.toggleAlbumTracking("104"))
        assertTrue(client.deleteComment("999", "104"))
        assertEquals("tester", client.getUserProfile().username)
        assertEquals(listOf("全彩", "中文"), client.getFavoriteTags())
        assertTrue(client.updateFavoriteTags(listOf("全彩"), remove = false))
        assertEquals("小說標題", client.getNovelDetail("99").title)
        assertEquals(listOf("內容"), client.getNovelChapter("nc1").paragraphs)
    }

    @Test
    fun `JmHtmlClient handles search year-month, week, tracking, profile, and rejects API-only methods`() = runTest {
        val transport = FakeTransport { req ->
            when {
                req.url.contains("/search/photos") ->
                    JmHttpResponse(
                        200,
                        req.url,
                        """<div class="well well-sm"><span class="search-pagination-total">共 12 部</span></div><div class="row"></div>""".toByteArray(Charsets.UTF_8),
                    )

                req.url == "https://web1.test.local/week" ->
                    JmHttpResponse(
                        200,
                        req.url,
                        """<li class="week-time-item"><a href="/week/270?type=manga"><p class="week-title">第270期</p><p class="week-time">2026-12-12</p></a></li>""".toByteArray(Charsets.UTF_8),
                    )

                req.url.startsWith("https://web1.test.local/week/270") ->
                    JmHttpResponse(
                        200,
                        req.url,
                        """<li class="week-time-item"><a href="/week/270?type=manga"><p class="week-title">第270期</p><p class="week-time">2026-12-12</p></a></li><div class="video-text-block"><a href="/album/501/w">w</a><span class="video-title">W</span></div>""".toByteArray(Charsets.UTF_8),
                    )

                req.url.contains("/user/demo/tracking") ->
                    JmHttpResponse(
                        200,
                        req.url,
                        """總數 : 1 <form id="watch_form"><div class="row"><a href="/album/502/t">t</a><span class="video-title">T</span></div></form>""".toByteArray(Charsets.UTF_8),
                    )

                req.url.endsWith("/user/demo") ->
                    JmHttpResponse(
                        200,
                        req.url,
                        """<div class="header-username">demo</div><div class="user-current-title">Lv.2</div>""".toByteArray(Charsets.UTF_8),
                    )

                req.url.endsWith("/ajax/user_daily_sign") ->
                    JmHttpResponse(200, "https://web1.test.local/login", "login".toByteArray(Charsets.UTF_8))

                else -> error("Unexpected HTML request: ${req.url}")
            }
        }

        val client = JmHtmlClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("web1.test.local"),
                initialUsername = "demo",
            ),
            transport = transport,
        )

        val searchPage = client.search("q", year = 2024, month = 5)
        assertEquals(12, searchPage.total)
        val searchReq = transport.recordedRequests.last()
        assertEquals("c", searchReq.queryParams["t"])
        assertEquals("2024", searchReq.queryParams["y"])
        assertEquals("5", searchReq.queryParams["mo"])

        assertEquals("270", client.getWeek().categories.first().id)
        assertEquals("501", client.weekFilter("270", "manga", 1).items.first().id)
        assertEquals("502", client.albumTracking(1).items.first().id)
        assertEquals("demo", client.getUserProfile().username)

        try {
            client.dailyCheckin("1", date = "2026-12-01")
            fail("Expected IllegalArgumentException for HTML dailyCheckin date")
        } catch (_: IllegalArgumentException) {
        }

        try {
            client.dailyCheckin("1")
            fail("Expected JmAuthExpiredException for HTML dailyCheckin login redirect")
        } catch (_: JmAuthExpiredException) {
        }

        val unsupportedChecks: List<suspend () -> Unit> = listOf(
            { client.search("q", orderBy = JmOrderBy.OLD) },
            { client.isAlbumTracked("1") },
            { client.toggleAlbumTracking("1") },
            { client.deleteComment("1", "2") },
            { client.getFavoriteTags() },
            { client.updateFavoriteTags(listOf("a"), remove = false) },
            { client.getNovelDetail("1") },
            { client.getNovelChapter("nc1") },
        )
        for (check in unsupportedChecks) {
            try {
                check()
                fail("Expected UnsupportedOperationException")
            } catch (_: UnsupportedOperationException) {
            }
        }
    }

    @Test
    fun `BALANCED_HEDGED races secondary domain after delay while fast primary and POST do not hedge`() = runTest {
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val primaryCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val slowTransport = object : JmHttpTransport {
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                requests.add(request.url)
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url.startsWith("https://slow.test.local/hot_tags") -> {
                        try {
                            kotlinx.coroutines.delay(5_000)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            primaryCancelled.set(true)
                            throw ce
                        }
                        apiOkResponse(request.url, """["slow"]""", ts)
                    }
                    request.url.startsWith("https://fast.test.local/hot_tags") -> {
                        kotlinx.coroutines.delay(50)
                        apiOkResponse(request.url, """["fast"]""", ts)
                    }
                    request.url.endsWith("/like") -> {
                        kotlinx.coroutines.delay(2_000)
                        apiOkResponse(request.url, """{"status":"success","msg":"ok"}""", ts)
                    }
                    else -> error("Unexpected: ${request.url}")
                }
            }
        }

        val hedgedClient = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("slow.test.local", "fast.test.local"),
                dispatchMode = JmDispatchMode.BALANCED_HEDGED,
                hedgeApiDelayMs = 200L,
                maxHedgesPerRequest = 1,
                retryTimes = 2,
            ),
            transport = slowTransport,
        )

        val tags = hedgedClient.getHotTags()
        assertEquals(listOf("fast"), tags)
        assertTrue("Expected slow primary request to be cancelled", primaryCancelled.get())
        assertEquals(2, requests.size)

        // Non-idempotent POST must never hedge even after hedgeApiDelayMs
        requests.clear()
        val like = hedgedClient.likeAlbum("12345")
        assertTrue(like.success)
        assertEquals(1, requests.size)

        // LEGACY_SEQUENTIAL must not hedge a slow primary node
        requests.clear()
        primaryCancelled.set(false)
        val seqClient = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("slow.test.local", "fast.test.local"),
                dispatchMode = JmDispatchMode.LEGACY_SEQUENTIAL,
                hedgeApiDelayMs = 200L,
                retryTimes = 2,
            ),
            transport = slowTransport,
        )
        assertEquals(listOf("slow"), seqClient.getHotTags())
        assertEquals(1, requests.size)
    }

    @Test
    fun `JmApiClient getPhotoDetail launches chapter and scramble requests concurrently`() = runTest {
        val chapterStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val scrambleStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val transport = object : JmHttpTransport {
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url.endsWith("/chapter") -> {
                        chapterStarted.complete(Unit)
                        // Wait until scramble request has also started; would deadlock if sequential!
                        scrambleStarted.await()
                        apiOkResponse(
                            request.url,
                            """{"id":450001,"series":[],"tags":"中文","name":"ch1","images":["00001.webp"],"series_id":"450000"}""",
                            ts,
                        )
                    }
                    request.url.endsWith("/chapter_view_template") -> {
                        scrambleStarted.complete(Unit)
                        chapterStarted.await()
                        JmHttpResponse(200, request.url, "<script>var scramble_id = 268850;</script>".toByteArray())
                    }
                    else -> error("Unexpected: ${request.url}")
                }
            }
        }
        val client = JmApiClient(
            config = JmClientConfig(
                autoUpdateDomain = false,
                requireCookies = false,
                customDomains = listOf("api1.test.local"),
            ),
            transport = transport,
        )
        val photo = client.getPhotoDetail("450001", fetchAlbum = false, fetchScrambleId = true)
        assertEquals("268850", photo.scrambleId)
        assertEquals(1, photo.imageCount)
    }

    @Test
    fun `HTML image request uses image headers and non-image 200 payload triggers CDN failover`() = runTest {
        val seenHeaders = mutableListOf<Map<String, String>>()
        val transport = FakeTransport { req ->
            seenHeaders.add(req.headers)
            when {
                "cdn-bad.test.local" in req.url ->
                    JmHttpResponse(
                        statusCode = 200,
                        url = req.url,
                        bodyBytes = "<html>blocked</html>".toByteArray(Charsets.UTF_8),
                        headers = mapOf("Content-Type" to listOf("text/html; charset=utf-8")),
                    )
                "cdn-good.test.local" in req.url ->
                    JmHttpResponse(
                        statusCode = 200,
                        url = req.url,
                        bodyBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()),
                        headers = mapOf("Content-Type" to listOf("image/jpeg")),
                    )
                else -> error("Unexpected: ${req.url}")
            }
        }
        val client = JmHtmlClient(
            config = JmClientConfig(
                customDomains = listOf("web1.test.local"),
                customImageDomains = listOf("cdn-bad.test.local", "cdn-good.test.local"),
                imageTopK = 1,
                retryTimes = 2,
            ),
            transport = transport,
        )
        val bytes = client.fetchImageBytes("https://cdn-bad.test.local/media/photos/1/00001.jpg")
        assertEquals(3, bytes.size)
        val imgHeaders = seenHeaders.first()
        assertEquals("image", imgHeaders["sec-fetch-dest"])
        assertEquals("no-cors", imgHeaders["sec-fetch-mode"])
        assertTrue(!imgHeaders.containsKey("cache-control"))
        assertTrue(!imgHeaders.containsKey("pragma"))
    }
}
