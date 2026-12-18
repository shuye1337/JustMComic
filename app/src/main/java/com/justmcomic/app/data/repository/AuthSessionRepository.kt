package com.justmcomic.app.data.repository

import android.content.Context
import com.justmcomic.app.data.model.UserSession
import com.justmcomic.jm.JmLoginResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AuthSessionRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _session = MutableStateFlow(loadSession())
    val session: StateFlow<UserSession?> = _session.asStateFlow()

    val current: UserSession? get() = _session.value

    private fun loadSession(): UserSession? {
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        return runCatching { json.decodeFromString<UserSession>(raw) }.getOrNull()
    }

    fun saveLoginResult(result: JmLoginResult) {
        val updated = UserSession(
            username = result.username,
            uid = result.uid,
            email = result.email,
            levelName = result.levelName,
            level = result.level,
            expPercent = result.expPercent,
            exp = result.exp,
            nextLevelExp = result.nextLevelExp,
            coin = result.coin,
            albumFavorites = result.albumFavorites,
            albumFavoritesMax = result.albumFavoritesMax,
            cookies = result.cookies,
            isExpired = false,
        )
        saveSession(updated)
    }

    fun updateCookies(cookies: Map<String, String>) {
        val existing = _session.value ?: return
        if (cookies == existing.cookies) return
        saveSession(existing.copy(cookies = cookies))
    }

    fun markSessionExpired() {
        val existing = _session.value ?: return
        if (!existing.isExpired) {
            saveSession(existing.copy(isExpired = true))
        }
    }

    fun clearSession() {
        _session.value = null
        prefs.edit().remove(KEY_SESSION).apply()
    }

    private fun saveSession(session: UserSession) {
        _session.value = session
        prefs.edit().putString(KEY_SESSION, json.encodeToString(session)).apply()
    }

    companion object {
        private const val PREFS_NAME = "justmcomic_auth"
        private const val KEY_SESSION = "user_session_json"
    }
}
