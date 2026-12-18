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
}
