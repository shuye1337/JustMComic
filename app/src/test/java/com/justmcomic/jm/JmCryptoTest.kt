package com.justmcomic.jm

import org.junit.Assert.assertEquals
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

class JmCryptoTest {

    @Test
    fun `md5Hex and tokenAndTokenParam match expected values`() {
        val ts = 1700566805L
        val (token, tokenParam) = JmCrypto.tokenAndTokenParam(ts, version = "1.6.3")
        assertEquals("1700566805,1.6.3", tokenParam)
        assertEquals(JmCrypto.md5Hex("1700566805${JmConstants.APP_TOKEN_SECRET}"), token)
        assertEquals(32, token.length)
    }

    @Test
    fun `decodeRespData decrypts AES-256-ECB PKCS7 padded payload`() {
        val ts = "1700566805"
        val plaintexts = listOf(
            """{"msg":"Jcoin:40 EXP:40"}""",
            """{"a":1,"b":"123456789012345"}""", // exact 16-byte multiple (full 16-byte padding block)
            """{"Server":["www.example1.com","www.example2.com"]}""",
        )

        for (plain in plaintexts) {
            val secret = if (ts.isEmpty()) JmConstants.API_DOMAIN_SERVER_SECRET else JmConstants.APP_DATA_SECRET
            val encryptedB64 = encryptForTest(plain, ts, secret)
            val decoded = JmCrypto.decodeRespData(encryptedB64, ts, secret)
            assertEquals(plain, decoded)
        }
    }

    @Test
    fun `decodeRespData works with empty ts for domain server payload`() {
        val payload = """{"Server":["api1.example.com","api2.example.com"]}"""
        val encrypted = encryptForTest(payload, "", JmConstants.API_DOMAIN_SERVER_SECRET)
        val decoded = JmCrypto.decodeRespData("  $encrypted \n", "", JmConstants.API_DOMAIN_SERVER_SECRET)
        assertEquals(payload, decoded)
    }

    companion object {
        fun encryptForTest(plain: String, ts: String, secret: String = JmConstants.APP_DATA_SECRET): String {
            val raw = plain.toByteArray(Charsets.UTF_8)
            val padLen = 16 - (raw.size % 16)
            val padded = ByteArray(raw.size + padLen)
            System.arraycopy(raw, 0, padded, 0, raw.size)
            for (i in raw.size until padded.size) {
                padded[i] = padLen.toByte()
            }
            val keyBytes = JmCrypto.md5Hex("$ts$secret").toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
            return Base64.encode(cipher.doFinal(padded))
        }
    }
}
