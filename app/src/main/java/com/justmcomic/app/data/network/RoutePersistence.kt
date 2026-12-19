package com.justmcomic.app.data.network

import android.content.Context
import android.content.SharedPreferences
import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ProxyType
import com.justmcomic.jm.DomainRouteSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PersistedRouteSnapshot(
    val domains: List<String> = emptyList(),
    val imageDomains: List<String> = emptyList(),
    val domainLatencies: Map<String, Long> = emptyMap(),
    val imageDomainLatencies: Map<String, Long> = emptyMap(),
    val appVersion: String? = null,
    val updatedAtMillis: Long = 0L,
) {
    fun toDomainSnapshot(): DomainRouteSnapshot = DomainRouteSnapshot(
        domains = domains,
        imageDomains = imageDomains,
        domainLatencies = domainLatencies,
        imageDomainLatencies = imageDomainLatencies,
    )
}

/**
 * Persists discovered domains, EMA latencies, and server app version per `(clientMode, proxy)`
 * so cold starts skip blocking discovery probes.
 */
class RoutePersistence(
    private val prefs: SharedPreferences,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(settings: AppSettings): PersistedRouteSnapshot? {
        val key = routeKey(settings)
        val raw = prefs.getString(key, null) ?: return null
        val snapshot = runCatching { json.decodeFromString<PersistedRouteSnapshot>(raw) }.getOrNull()
            ?: return null
        if (clockMillis() - snapshot.updatedAtMillis > SNAPSHOT_MAX_AGE_MS) {
            return null
        }
        return snapshot
    }

    fun save(
        settings: AppSettings,
        snapshot: DomainRouteSnapshot,
        appVersion: String? = null,
    ) {
        val persisted = PersistedRouteSnapshot(
            domains = snapshot.domains,
            imageDomains = snapshot.imageDomains,
            domainLatencies = snapshot.domainLatencies,
            imageDomainLatencies = snapshot.imageDomainLatencies,
            appVersion = appVersion,
            updatedAtMillis = clockMillis(),
        )
        prefs.edit().putString(routeKey(settings), json.encodeToString(persisted)).apply()
    }

    fun isStaleForBackgroundRefresh(snapshot: PersistedRouteSnapshot?): Boolean {
        if (snapshot == null) return true
        return clockMillis() - snapshot.updatedAtMillis > BACKGROUND_REFRESH_AGE_MS
    }

    companion object {
        private const val PREFS_NAME = "justmcomic_route_cache"
        const val SNAPSHOT_MAX_AGE_MS = 24L * 60L * 60_000L
        const val BACKGROUND_REFRESH_AGE_MS = 30L * 60_000L

        fun routeKey(settings: AppSettings): String {
            val proxyPart = if (settings.proxyType == ProxyType.DIRECT || settings.proxyHost.isBlank()) {
                "DIRECT"
            } else {
                "${settings.proxyType.name}:${settings.proxyHost.trim()}:${settings.proxyPort}"
            }
            return "route:${settings.clientMode.name}|$proxyPart"
        }
    }
}
