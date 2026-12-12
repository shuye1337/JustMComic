package com.justmcomic.jm

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/**
 * Request signing and AES-256-ECB payload decryption for JMComic's mobile API.
 */
object JmCrypto {

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
    }

    /**
     * Computes `(token, tokenparam)` headers for mobile API requests.
     */
    fun tokenAndTokenParam(
        ts: Long,
        version: String = JmConstants.DEFAULT_APP_VERSION,
        secret: String = JmConstants.APP_TOKEN_SECRET,
    ): Pair<String, String> {
        val tokenParam = "$ts,$version"
        val token = md5Hex("$ts$secret")
        return token to tokenParam
    }

    /**
     * Decrypts a Base64-encoded AES-256-ECB API `data` payload using `md5Hex("$ts$secret")`.
     */
    fun decodeRespData(
        base64Data: String,
        ts: String,
        secret: String = JmConstants.APP_DATA_SECRET,
    ): String {
        val cleaned = base64Data.filterNot { it.isWhitespace() }
        val encryptedBytes = Base64.decode(cleaned)
        val keyBytes = md5Hex("$ts$secret").toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        val decrypted = cipher.doFinal(encryptedBytes)
        if (decrypted.isEmpty()) return ""

        val padLen = decrypted.last().toInt() and 0xFF
        val contentLen = if (padLen in 1..16 && padLen <= decrypted.size) {
            decrypted.size - padLen
        } else {
            decrypted.size
        }
        return String(decrypted, 0, contentLen, Charsets.UTF_8)
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
