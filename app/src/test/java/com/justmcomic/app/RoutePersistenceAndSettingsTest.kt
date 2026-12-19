package com.justmcomic.app

import android.content.SharedPreferences
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.model.NetworkDispatchMode
import com.justmcomic.app.data.model.ProxyType
import com.justmcomic.app.data.network.RoutePersistence
import com.justmcomic.jm.DomainRouteSnapshot
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

private class SimpleInMemoryPrefs : SharedPreferences {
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
            for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
        }
    }
}

class RoutePersistenceAndSettingsTest {

    @Test
    fun `legacy AppSettings JSON without networkDispatchMode defaults to BALANCED_HEDGED`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """{"clientMode":"API","language":"TW","enableClientCache":true}"""
        val decoded = json.decodeFromString<AppSettings>(legacyJson)
        assertEquals(NetworkDispatchMode.BALANCED_HEDGED, decoded.networkDispatchMode)
    }

    @Test
    fun `RoutePersistence isolates snapshots by protocol and proxy and tracks staleness`() {
        var nowMs = 1_000L
        val persistence = RoutePersistence(SimpleInMemoryPrefs(), clockMillis = { nowMs })

        val apiDirect = AppSettings(clientMode = ClientProtocolMode.API, proxyType = ProxyType.DIRECT)
        val apiProxy = AppSettings(
            clientMode = ClientProtocolMode.API,
            proxyType = ProxyType.SOCKS,
            proxyHost = "127.0.0.1",
            proxyPort = 7890,
        )
        val htmlDirect = AppSettings(clientMode = ClientProtocolMode.HTML, proxyType = ProxyType.DIRECT)

        persistence.save(
            settings = apiDirect,
            snapshot = DomainRouteSnapshot(
                domains = listOf("api-direct.test"),
                imageDomains = listOf("img-direct.test"),
                domainLatencies = mapOf("api-direct.test" to 120L),
                imageDomainLatencies = mapOf("img-direct.test" to 90L),
            ),
            appVersion = "2.2.1",
        )
        persistence.save(
            settings = apiProxy,
            snapshot = DomainRouteSnapshot(
                domains = listOf("api-proxy.test"),
                imageDomains = listOf("img-proxy.test"),
                domainLatencies = mapOf("api-proxy.test" to 45L),
                imageDomainLatencies = emptyMap(),
            ),
        )

        val loadedDirect = persistence.load(apiDirect)
        assertNotNull(loadedDirect)
        assertEquals(listOf("api-direct.test"), loadedDirect!!.domains)
        assertEquals("2.2.1", loadedDirect.appVersion)
        assertFalse(persistence.isStaleForBackgroundRefresh(loadedDirect))

        assertEquals(listOf("api-proxy.test"), persistence.load(apiProxy)?.domains)
        assertNull(persistence.load(htmlDirect))

        // After 31 minutes: still usable for warm start, but flagged for background refresh
        nowMs += 31L * 60_000L
        assertTrue(persistence.isStaleForBackgroundRefresh(persistence.load(apiDirect)))

        // After 25 hours: expired completely
        nowMs += 25L * 60L * 60_000L
        assertNull(persistence.load(apiDirect))
    }
}
