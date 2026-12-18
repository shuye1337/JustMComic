package com.justmcomic.app

import android.content.SharedPreferences
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.network.JmClientManager
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.CredentialCipher
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.jm.JmConstants
import com.justmcomic.jm.JmCryptoTest
import com.justmcomic.jm.JmHttpRequest
import com.justmcomic.jm.JmHttpResponse
import com.justmcomic.jm.JmHttpTransport
import com.justmcomic.jm.JmLoginResult
import com.justmcomic.jm.JmRetryExhaustedException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private class InMemorySharedPreferences : SharedPreferences {
    private val map = ConcurrentHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = map.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
        override fun clear() = apply { clearAll = true }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            if (clearAll) map.clear()
            for ((k, v) in pending) {
                if (v == null) map.remove(k) else map[k] = v
            }
        }
    }
}

private class ReversingTestCipher : CredentialCipher {
    override fun encrypt(plainText: String): String = "enc:" + plainText.reversed()
    override fun decrypt(cipherText: String): String? =
        if (cipherText.startsWith("enc:")) cipherText.removePrefix("enc:").reversed() else null
}

class AuthSessionAndClientManagerTest {

    private fun apiOkResponse(url: String, plainJson: String, ts: String): JmHttpResponse {
        val encrypted = JmCryptoTest.encryptForTest(plainJson, ts)
        val body = """{"code":200,"data":"$encrypted"}"""
        return JmHttpResponse(200, url, body.toByteArray(Charsets.UTF_8))
    }

    private fun apiAuthFailResponse(url: String, ts: String): JmHttpResponse {
        val encrypted = JmCryptoTest.encryptForTest("""{"type":"auth_fail"}""", ts)
        val body = """{"code":401,"errorMsg":"请先登录","data":"$encrypted"}"""
        return JmHttpResponse(401, url, body.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `AuthSessionRepository persists jwtToken and encrypted credentials and clears both on clearSession`() {
        val prefs = InMemorySharedPreferences()
        val repo = AuthSessionRepository(prefs, ReversingTestCipher())

        repo.saveLoginResult(
            JmLoginResult(
                username = "alice",
                uid = "42",
                avs = "avs_1",
                jwtToken = "jwt_1",
                cookies = mapOf("AVS" to "avs_1"),
            )
        )
        repo.saveCredentials("alice", "s3cr3t")

        val reloaded = AuthSessionRepository(prefs, ReversingTestCipher())
        assertEquals("jwt_1", reloaded.current?.jwtToken)
        assertEquals(mapOf("AVS" to "avs_1"), reloaded.current?.cookies)
        assertFalse(reloaded.current?.isExpired ?: true)
        val creds = reloaded.loadCredentials()
        assertNotNull(creds)
        assertEquals("alice", creds?.username)
        assertEquals("s3cr3t", creds?.password)

        // Ensure raw prefs do not store plaintext password
        val rawCredValue = prefs.all.values.joinToString("\n") { it.toString() }
        assertFalse(rawCredValue.contains("s3cr3t"))

        reloaded.clearSession()
        assertNull(reloaded.current)
        assertNull(reloaded.loadCredentials())
    }

    @Test
    fun `JmClientManager performs single-flight silent relogin across concurrent 401 failures`() = runTest {
        val settingsPrefs = InMemorySharedPreferences()
        val settingsRepo = SettingsRepository(settingsPrefs).apply {
            update {
                AppSettings(
                    clientMode = ClientProtocolMode.API,
                    customDomains = listOf("api1.test.local"),
                )
            }
        }
        val authPrefs = InMemorySharedPreferences()
        val authRepo = AuthSessionRepository(authPrefs, ReversingTestCipher()).apply {
            saveLoginResult(
                JmLoginResult(
                    username = "alice",
                    uid = "1001",
                    avs = "expired_avs",
                    jwtToken = "expired_jwt",
                    cookies = mapOf("AVS" to "expired_avs"),
                )
            )
            saveCredentials("alice", "pass123")
        }

        val loginCount = AtomicInteger(0)
        val transport = object : JmHttpTransport {
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url.endsWith("/login") -> {
                        val n = loginCount.incrementAndGet()
                        kotlinx.coroutines.delay(30)
                        apiOkResponse(
                            request.url,
                            """{"uid":"1001","username":"alice","s":"fresh_avs_$n","jwttoken":"fresh_jwt_$n","coin":88}""",
                            ts,
                        )
                    }
                    request.url.endsWith("/favorite") -> {
                        if (request.headers["Authorization"] == "Bearer fresh_jwt_1" &&
                            request.cookies["AVS"] == "fresh_avs_1"
                        ) {
                            apiOkResponse(request.url, """{"list":[],"folder_list":[],"total":"0"}""", ts)
                        } else {
                            apiAuthFailResponse(request.url, ts)
                        }
                    }
                    else -> error("Unexpected: ${request.url}")
                }
            }
        }

        val manager = JmClientManager(
            settingsRepository = settingsRepo,
            authSessionRepository = authRepo,
            transportFactory = { transport },
        )

        val results = (1..5).map {
            async { manager.currentClient().favoriteFolder(page = 1, username = "alice") }
        }.awaitAll()

        assertEquals(5, results.size)
        assertEquals(1, loginCount.get())
        assertEquals("fresh_jwt_1", authRepo.current?.jwtToken)
        assertEquals(mapOf("AVS" to "fresh_avs_1"), authRepo.current?.cookies)
        assertFalse(authRepo.current?.isExpired ?: true)
    }

    @Test
    fun `JmClientManager clears credentials and marks expired when silent relogin is rejected with 401`() = runTest {
        val settingsRepo = SettingsRepository(InMemorySharedPreferences()).apply {
            update {
                AppSettings(
                    clientMode = ClientProtocolMode.API,
                    customDomains = listOf("api1.test.local"),
                )
            }
        }
        val authRepo = AuthSessionRepository(InMemorySharedPreferences(), ReversingTestCipher()).apply {
            saveLoginResult(
                JmLoginResult(
                    username = "alice",
                    uid = "1001",
                    avs = "expired_avs",
                    jwtToken = "expired_jwt",
                    cookies = mapOf("AVS" to "expired_avs"),
                )
            )
            saveCredentials("alice", "wrong_pass")
        }

        val loginCount = AtomicInteger(0)
        val transport = object : JmHttpTransport {
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url.endsWith("/login") -> {
                        loginCount.incrementAndGet()
                        JmHttpResponse(401, request.url, """{"code":401,"errorMsg":"密码错误"}""".toByteArray())
                    }
                    request.url.endsWith("/favorite") -> apiAuthFailResponse(request.url, ts)
                    else -> error("Unexpected: ${request.url}")
                }
            }
        }

        val manager = JmClientManager(
            settingsRepository = settingsRepo,
            authSessionRepository = authRepo,
            transportFactory = { transport },
        )

        try {
            manager.currentClient().favoriteFolder(username = "alice")
            fail("Expected failure")
        } catch (t: Throwable) {
            manager.handleAuthExceptionIfNeeded(t)
        }

        assertEquals(1, loginCount.get())
        assertTrue(authRepo.current?.isExpired == true)
        assertNull(authRepo.loadCredentials())
    }

    @Test
    fun `JmClientManager keeps credentials and unexpired session when silent relogin hits network failure`() = runTest {
        val settingsRepo = SettingsRepository(InMemorySharedPreferences()).apply {
            update {
                AppSettings(
                    clientMode = ClientProtocolMode.API,
                    customDomains = listOf("api1.test.local"),
                )
            }
        }
        val authRepo = AuthSessionRepository(InMemorySharedPreferences(), ReversingTestCipher()).apply {
            saveLoginResult(
                JmLoginResult(
                    username = "alice",
                    uid = "1001",
                    avs = "expired_avs",
                    jwtToken = "expired_jwt",
                    cookies = mapOf("AVS" to "expired_avs"),
                )
            )
            saveCredentials("alice", "pass123")
        }

        val transport = object : JmHttpTransport {
            override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
                val ts = request.headers["tokenparam"]?.substringBefore(',').orEmpty()
                return when {
                    request.url.endsWith("/login") -> throw IOException("network down")
                    request.url.endsWith("/favorite") -> apiAuthFailResponse(request.url, ts)
                    else -> error("Unexpected: ${request.url}")
                }
            }
        }

        val manager = JmClientManager(
            settingsRepository = settingsRepo,
            authSessionRepository = authRepo,
            transportFactory = { transport },
        )

        try {
            manager.currentClient().favoriteFolder(username = "alice")
            fail("Expected network failure")
        } catch (e: JmRetryExhaustedException) {
            manager.handleAuthExceptionIfNeeded(e)
        }

        assertFalse(authRepo.current?.isExpired ?: true)
        assertNotNull(authRepo.loadCredentials())
    }
}
