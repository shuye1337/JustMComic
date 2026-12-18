package com.justmcomic.app

import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.model.ProxyType
import com.justmcomic.app.data.model.ReaderMode
import com.justmcomic.app.data.model.ThemeMode
import com.justmcomic.app.data.model.UserSession
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Proxy

class AppModelsSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `AppSettings round-trips through JSON and builds Proxy correctly`() {
        val original = AppSettings(
            clientMode = ClientProtocolMode.HTML,
            customDomains = listOf("18comic.vip"),
            customImageDomains = listOf("cdn.example.com"),
            proxyType = ProxyType.SOCKS,
            proxyHost = "127.0.0.1",
            proxyPort = 1080,
            language = "CN",
            enableClientCache = false,
            useDynamicColor = false,
            themeMode = ThemeMode.DARK,
            useAmoledDark = true,
            defaultReaderMode = ReaderMode.PAGED_R2L,
            volumeKeyTurnPage = false,
            keepScreenOn = false,
            webtoonPageSpacingDp = 8,
            showReaderStatusHud = false,
            readerBrightness = 0.7f,
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<AppSettings>(encoded)
        assertEquals(original, decoded)

        val proxy = decoded.toJavaProxy()
        assertNotNull(proxy)
        assertEquals(Proxy.Type.SOCKS, proxy!!.type())

        assertNull(original.copy(proxyType = ProxyType.DIRECT).toJavaProxy())
        assertNull(original.copy(proxyHost = "   ").toJavaProxy())
    }

    @Test
    fun `UserSession round-trips through JSON`() {
        val session = UserSession(
            username = "tester",
            uid = "10086",
            levelName = "Lv5",
            level = 5,
            expPercent = 64,
            coin = 120,
            albumFavorites = 12,
            albumFavoritesMax = 500,
            cookies = mapOf("AVS" to "abc123"),
            isExpired = false,
        )
        val decoded = json.decodeFromString<UserSession>(json.encodeToString(session))
        assertEquals(session, decoded)
    }
}
