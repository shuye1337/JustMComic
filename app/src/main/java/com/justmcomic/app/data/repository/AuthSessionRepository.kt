package com.justmcomic.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.justmcomic.app.data.model.SavedCredentials
import com.justmcomic.app.data.model.UserSession
import com.justmcomic.jm.JmLoginResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CredentialCipher {
    fun encrypt(plainText: String): String?
    fun decrypt(cipherText: String): String?
}

class AndroidKeyStoreCredentialCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : CredentialCipher {

    override fun encrypt(plainText: String): String? = runCatching {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        "$ivB64:$dataB64"
    }.getOrNull()

    override fun decrypt(cipherText: String): String? = runCatching {
        val sep = cipherText.indexOf(':')
        if (sep <= 0) return null
        val iv = Base64.decode(cipherText.substring(0, sep), Base64.NO_WRAP)
        val encrypted = Base64.decode(cipherText.substring(sep + 1), Base64.NO_WRAP)
        val secretKey = getExistingSecretKey() ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun getExistingSecretKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "justmcomic_cred_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

class AuthSessionRepository(
    private val prefs: SharedPreferences,
    private val credentialCipher: CredentialCipher = AndroidKeyStoreCredentialCipher(),
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        credentialCipher = AndroidKeyStoreCredentialCipher(),
    )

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
            jwtToken = result.jwtToken,
            authUpdatedAtMillis = System.currentTimeMillis(),
            isExpired = false,
        )
        saveSession(updated)
    }

    fun saveCredentials(username: String, password: String) {
        val u = username.trim()
        if (u.isEmpty() || password.isEmpty()) return
        val payload = json.encodeToString(SavedCredentials(username = u, password = password))
        val encrypted = credentialCipher.encrypt(payload) ?: return
        prefs.edit().putString(KEY_CREDENTIALS, encrypted).apply()
    }

    fun loadCredentials(): SavedCredentials? {
        val encrypted = prefs.getString(KEY_CREDENTIALS, null) ?: return null
        val plain = credentialCipher.decrypt(encrypted) ?: return null
        return runCatching { json.decodeFromString<SavedCredentials>(plain) }
            .getOrNull()
            ?.takeIf { it.username.isNotBlank() && it.password.isNotEmpty() }
    }

    fun clearCredentials() {
        prefs.edit().remove(KEY_CREDENTIALS).apply()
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
        prefs.edit()
            .remove(KEY_SESSION)
            .remove(KEY_CREDENTIALS)
            .apply()
    }

    private fun saveSession(session: UserSession) {
        _session.value = session
        prefs.edit().putString(KEY_SESSION, json.encodeToString(session)).apply()
    }

    companion object {
        private const val PREFS_NAME = "justmcomic_auth"
        private const val KEY_SESSION = "user_session_json"
        private const val KEY_CREDENTIALS = "saved_credentials_enc"
    }
}
