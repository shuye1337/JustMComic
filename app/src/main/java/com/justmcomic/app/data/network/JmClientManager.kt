package com.justmcomic.app.data.network

import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.model.NetworkDispatchMode
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.jm.DomainRouteSnapshot
import com.justmcomic.jm.JmApiClient
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmClient
import com.justmcomic.jm.JmClientConfig
import com.justmcomic.jm.JmDispatchMode
import com.justmcomic.jm.JmHtmlClient
import com.justmcomic.jm.JmHttpTransport
import com.justmcomic.jm.JmLoginResult
import com.justmcomic.jm.JmResponseException
import com.justmcomic.jm.JmTextParser
import com.justmcomic.jm.OkHttpTransport
import com.justmcomic.jm.RouteLatency
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class JmClientManager(
    private val settingsRepository: SettingsRepository,
    private val authSessionRepository: AuthSessionRepository,
    private val transportFactory: ((JmClientConfig) -> JmHttpTransport)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val routePersistence: RoutePersistence? = null,
    private val networkMonitor: NetworkMonitor? = null,
) {
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reloginMutex = Mutex()
    private val routeRefreshMutex = Mutex()

    @Volatile
    private var lastBackgroundRefreshAtMillis: Long = 0L

    @Volatile
    private var lastReloginSuccessAtMillis: Long = 0L

    @Volatile
    private var lastReloginTokenSnapshot: Pair<Map<String, String>, String?>? = null

    @Volatile
    private var reloginBlockedForSession: Boolean = false

    private val _client = MutableStateFlow(
        buildClient(
            settings = settingsRepository.current,
            cookies = authSessionRepository.current?.cookies.orEmpty(),
        )
    )
    val clientFlow: StateFlow<JmClient> = _client.asStateFlow()

    init {
        if (networkMonitor != null) {
            backgroundScope.launch {
                networkMonitor.state.drop(1).collect { state ->
                    currentClient().resetNetworkPenalties()
                    if (state.kind != NetworkKind.OFFLINE && settingsRepository.current.customDomains.isEmpty()) {
                        scheduleBackgroundRouteRefresh(minIntervalMs = NETWORK_SWITCH_REFRESH_COOLDOWN_MS)
                    }
                }
            }
        }
    }

    fun currentClient(): JmClient = _client.value

    val isApiMode: Boolean
        get() = settingsRepository.current.clientMode == ClientProtocolMode.API

    fun rebuildClient() {
        val settings = settingsRepository.current
        val savedCookies = authSessionRepository.current?.cookies.orEmpty()
        _client.value = buildClient(settings, savedCookies)
    }

    suspend fun login(username: String, password: String): JmLoginResult {
        reloginBlockedForSession = false
        lastReloginSuccessAtMillis = 0L
        lastReloginTokenSnapshot = null

        val result = currentClient().login(username, password)
        authSessionRepository.saveLoginResult(result)
        authSessionRepository.saveCredentials(username, password)
        return result
    }

    fun logout() {
        reloginBlockedForSession = false
        lastReloginSuccessAtMillis = 0L
        lastReloginTokenSnapshot = null
        authSessionRepository.clearSession()
        rebuildClient()
    }

    fun clearCache() {
        currentClient().clearCache()
    }

    suspend fun discoverAvailableDomains(): List<RouteLatency> {
        val client = currentClient()
        val routes = client.selectBestRoutes()
        authSessionRepository.updateCookies(client.getCookies())
        persistRoutes(client)
        lastBackgroundRefreshAtMillis = clockMillis()
        return routes
    }

    suspend fun refreshSettingsFromServer(): String? {
        val client = currentClient()
        return if (client is JmApiClient) {
            val res = client.setting()
            authSessionRepository.updateCookies(client.getCookies())
            persistRoutes(client)
            res.imgHost
        } else {
            null
        }
    }

    fun persistRoutes(client: JmClient = currentClient()) {
        val persistence = routePersistence ?: return
        val snapshot = client.exportRouteSnapshot() ?: return
        val settings = settingsRepository.current
        val filtered = DomainRouteSnapshot(
            domains = if (settings.customDomains.isEmpty()) snapshot.domains else emptyList(),
            imageDomains = if (settings.customImageDomains.isEmpty()) snapshot.imageDomains else emptyList(),
            domainLatencies = snapshot.domainLatencies,
            imageDomainLatencies = snapshot.imageDomainLatencies,
        )
        val appVersion = (client as? JmApiClient)?.getCurrentAppVersion()
        persistence.save(settings, filtered, appVersion = appVersion)
    }

    private fun scheduleBackgroundRouteRefresh(minIntervalMs: Long = BACKGROUND_REFRESH_MIN_INTERVAL_MS) {
        if (networkMonitor?.state?.value?.kind == NetworkKind.OFFLINE) return
        val now = clockMillis()
        if (now - lastBackgroundRefreshAtMillis < minIntervalMs) return
        backgroundScope.launch {
            if (!routeRefreshMutex.tryLock()) return@launch
            try {
                if (clockMillis() - lastBackgroundRefreshAtMillis < minIntervalMs) return@launch
                lastBackgroundRefreshAtMillis = clockMillis()
                val client = currentClient()
                runCatching {
                    client.selectBestRoutes()
                    authSessionRepository.updateCookies(client.getCookies())
                    persistRoutes(client)
                }
            } finally {
                routeRefreshMutex.unlock()
            }
        }
    }

    fun handleAuthExceptionIfNeeded(error: Throwable) {
        if (error is JmAuthExpiredException) {
            authSessionRepository.markSessionExpired()
        }
    }

    private suspend fun trySilentRelogin(client: JmClient): Boolean {
        return reloginMutex.withLock {
            if (reloginBlockedForSession) return@withLock false

            // Deduplicate concurrent failures: if another coroutine just refreshed this client's tokens,
            // reuse the refreshed credentials instead of hammering /login again.
            val currentSnapshot = client.getCookies() to client.getJwtToken()
            val lastSnapshot = lastReloginTokenSnapshot
            if (
                lastSnapshot != null &&
                currentSnapshot == lastSnapshot &&
                clockMillis() - lastReloginSuccessAtMillis < RELOGIN_DEDUP_WINDOW_MS
            ) {
                return@withLock true
            }

            val creds = authSessionRepository.loadCredentials() ?: return@withLock false
            try {
                val result = client.login(creds.username, creds.password)
                authSessionRepository.saveLoginResult(result)
                lastReloginSuccessAtMillis = clockMillis()
                lastReloginTokenSnapshot = result.cookies to result.jwtToken
                true
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (isCredentialRejection(t)) {
                    reloginBlockedForSession = true
                    authSessionRepository.clearCredentials()
                    authSessionRepository.markSessionExpired()
                    false
                } else {
                    // Preserve saved credentials and session state on transient network / 5xx errors.
                    throw t
                }
            }
        }
    }

    private fun isCredentialRejection(error: Throwable): Boolean {
        if (error is JmAuthExpiredException) return true
        if (error !is JmResponseException) return false
        if (error.httpCode in 400..499) return true
        val apiCode = error.responseBody?.let { body ->
            runCatching {
                (JmTextParser.tryParseJsonObject(body)["code"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            }.getOrNull()
        }
        if (apiCode in 400..499) return true
        return error.message?.startsWith("登录失败") == true
    }

    private fun buildClient(
        settings: AppSettings,
        cookies: Map<String, String>,
    ): JmClient {
        val session = authSessionRepository.current
        val dispatchMode = when (settings.networkDispatchMode) {
            NetworkDispatchMode.BALANCED_HEDGED -> JmDispatchMode.BALANCED_HEDGED
            NetworkDispatchMode.LEGACY_SEQUENTIAL -> JmDispatchMode.LEGACY_SEQUENTIAL
        }
        val config = JmClientConfig(
            retryTimes = 5,
            timeoutSeconds = 30L,
            connectTimeoutSeconds = 8L,
            probeTimeoutSeconds = 5L,
            apiReadTimeoutSeconds = 15L,
            imageReadTimeoutSeconds = 25L,
            dispatchMode = dispatchMode,
            hedgeApiDelayMs = 1500L,
            hedgeImageDelayMs = 3000L,
            maxHedgesPerRequest = 1,
            imageTopK = 3,
            cacheMaxEntries = 200,
            enableCache = settings.enableClientCache,
            useFixedTimestamp = true,
            autoUpdateDomain = settings.customDomains.isEmpty(),
            autoSelectBestRoute = settings.customDomains.isEmpty(),
            requireCookies = true,
            useNewerAppVersion = true,
            customDomains = settings.customDomains,
            customImageDomains = settings.customImageDomains,
            initialCookies = cookies,
            initialJwtToken = session?.jwtToken,
            initialUsername = session?.username,
            initialUserId = session?.uid,
            proxy = settings.toJavaProxy(),
            language = settings.language,
        )
        lateinit var createdClient: JmClient
        val reauth: suspend () -> Boolean = { trySilentRelogin(createdClient) }
        val transport = transportFactory?.invoke(config) ?: OkHttpTransport(config = config)
        createdClient = when (settings.clientMode) {
            ClientProtocolMode.API -> JmApiClient(
                config = config,
                transport = transport,
                reauthProvider = reauth,
            )
            ClientProtocolMode.HTML -> JmHtmlClient(
                config = config,
                transport = transport,
                reauthProvider = reauth,
            )
        }

        val persisted = routePersistence?.load(settings)
        if (persisted != null) {
            val snapshotToImport = DomainRouteSnapshot(
                domains = if (settings.customDomains.isEmpty()) persisted.domains else emptyList(),
                imageDomains = if (settings.customImageDomains.isEmpty()) persisted.imageDomains else emptyList(),
                domainLatencies = persisted.domainLatencies,
                imageDomainLatencies = persisted.imageDomainLatencies,
            )
            createdClient.importRouteSnapshot(
                snapshot = snapshotToImport,
                overwriteDomains = true,
            )
            if (createdClient is JmApiClient) {
                createdClient.setInitialAppVersion(persisted.appVersion)
                if (settings.customDomains.isEmpty() && persisted.domains.isNotEmpty()) {
                    createdClient.markInitializedFromSnapshot()
                }
            } else if (createdClient is JmHtmlClient &&
                settings.customDomains.isEmpty() &&
                persisted.domains.isNotEmpty()
            ) {
                createdClient.markInitializedFromSnapshot()
            }
            if (routePersistence.isStaleForBackgroundRefresh(persisted) &&
                settings.customDomains.isEmpty() &&
                transportFactory == null
            ) {
                scheduleBackgroundRouteRefresh()
            }
        }

        return createdClient
    }

    companion object {
        private const val RELOGIN_DEDUP_WINDOW_MS = 10_000L
        private const val BACKGROUND_REFRESH_MIN_INTERVAL_MS = 60_000L
        private const val NETWORK_SWITCH_REFRESH_COOLDOWN_MS = 15_000L
    }
}
