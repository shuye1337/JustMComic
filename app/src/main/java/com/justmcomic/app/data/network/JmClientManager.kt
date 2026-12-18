package com.justmcomic.app.data.network

import com.justmcomic.app.data.model.AppSettings
import com.justmcomic.app.data.model.ClientProtocolMode
import com.justmcomic.app.data.repository.AuthSessionRepository
import com.justmcomic.app.data.repository.SettingsRepository
import com.justmcomic.jm.JmApiClient
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmClient
import com.justmcomic.jm.JmClientConfig
import com.justmcomic.jm.JmHtmlClient
import com.justmcomic.jm.JmLoginResult
import com.justmcomic.jm.RouteLatency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class JmClientManager(
    private val settingsRepository: SettingsRepository,
    private val authSessionRepository: AuthSessionRepository,
) {
    private val _client = MutableStateFlow(
        buildClient(
            settings = settingsRepository.current,
            cookies = authSessionRepository.current?.cookies.orEmpty(),
        )
    )
    val clientFlow: StateFlow<JmClient> = _client.asStateFlow()

    fun currentClient(): JmClient = _client.value

    val isApiMode: Boolean
        get() = settingsRepository.current.clientMode == ClientProtocolMode.API

    fun rebuildClient() {
        val settings = settingsRepository.current
        val savedCookies = authSessionRepository.current?.cookies.orEmpty()
        _client.value = buildClient(settings, savedCookies)
    }

    suspend fun login(username: String, password: String): JmLoginResult {
        val result = currentClient().login(username, password)
        authSessionRepository.saveLoginResult(result)
        return result
    }

    fun logout() {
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
        return routes
    }

    suspend fun refreshSettingsFromServer(): String? {
        val client = currentClient()
        return if (client is JmApiClient) {
            val res = client.setting()
            authSessionRepository.updateCookies(client.getCookies())
            res.imgHost
        } else {
            null
        }
    }

    fun handleAuthExceptionIfNeeded(error: Throwable) {
        if (error is JmAuthExpiredException) {
            authSessionRepository.markSessionExpired()
        }
    }

    private fun buildClient(
        settings: AppSettings,
        cookies: Map<String, String>,
    ): JmClient {
        val config = JmClientConfig(
            retryTimes = 5,
            timeoutSeconds = 30L,
            enableCache = settings.enableClientCache,
            useFixedTimestamp = true,
            autoUpdateDomain = settings.customDomains.isEmpty(),
            autoSelectBestRoute = settings.customDomains.isEmpty(),
            requireCookies = true,
            useNewerAppVersion = true,
            customDomains = settings.customDomains,
            customImageDomains = settings.customImageDomains,
            initialCookies = cookies,
            proxy = settings.toJavaProxy(),
            language = settings.language,
        )
        return when (settings.clientMode) {
            ClientProtocolMode.API -> JmApiClient(config = config)
            ClientProtocolMode.HTML -> JmHtmlClient(config = config)
        }
    }
}
