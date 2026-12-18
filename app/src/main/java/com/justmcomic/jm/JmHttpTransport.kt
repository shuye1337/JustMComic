package com.justmcomic.jm

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * HTTP request descriptor used by [JmHttpTransport].
 */
data class JmHttpRequest(
    val url: String,
    val method: Method = Method.GET,
    val headers: Map<String, String> = emptyMap(),
    val queryParams: Map<String, String> = emptyMap(),
    val formBody: Map<String, String> = emptyMap(),
    val cookies: Map<String, String> = emptyMap(),
    val followRedirects: Boolean = true,
) {
    enum class Method { GET, POST }
}

/**
 * HTTP response descriptor returned by [JmHttpTransport].
 */
data class JmHttpResponse(
    val statusCode: Int,
    val url: String,
    val bodyBytes: ByteArray,
    val headers: Map<String, List<String>> = emptyMap(),
    val cookies: Map<String, String> = emptyMap(),
    val redirectCount: Int = 0,
) {
    val bodyText: String by lazy(LazyThreadSafetyMode.NONE) {
        String(bodyBytes, Charsets.UTF_8)
    }

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is JmHttpResponse) return false
        return statusCode == other.statusCode &&
            url == other.url &&
            bodyBytes.contentEquals(other.bodyBytes) &&
            headers == other.headers &&
            cookies == other.cookies &&
            redirectCount == other.redirectCount
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + url.hashCode()
        result = 31 * result + bodyBytes.contentHashCode()
        result = 31 * result + headers.hashCode()
        result = 31 * result + cookies.hashCode()
        result = 31 * result + redirectCount
        return result
    }
}

/**
 * Pluggable transport abstraction so clients use OkHttp in production and fakes in tests.
 */
interface JmHttpTransport {
    suspend fun execute(request: JmHttpRequest): JmHttpResponse
}

/**
 * Default [JmHttpTransport] backed by [OkHttpClient] with explicit per-request cookie handling
 * (mirrors curl_cffi `discard_cookies=True` to avoid cross-domain or stale cookie pollution).
 */
class OkHttpTransport(
    baseClient: OkHttpClient? = null,
    config: JmClientConfig = JmClientConfig(),
) : JmHttpTransport {

    private val redirectClient: OkHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
        .connectTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .apply {
            if (config.proxy != null) {
                proxy(config.proxy)
            }
        }
        .build()

    private val noRedirectClient: OkHttpClient = redirectClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun execute(request: JmHttpRequest): JmHttpResponse {
        val urlBuilder = request.url.toHttpUrl().newBuilder()
        for ((k, v) in request.queryParams) {
            urlBuilder.addQueryParameter(k, v)
        }

        val okReqBuilder = Request.Builder().url(urlBuilder.build())
        for ((k, v) in request.headers) {
            // Let OkHttp manage Accept-Encoding so transparent GZIP decompression stays active.
            if (k.equals("Accept-Encoding", ignoreCase = true)) continue
            okReqBuilder.header(k, v)
        }
        if (request.cookies.isNotEmpty()) {
            val cookieHeader = request.cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
            okReqBuilder.header("Cookie", cookieHeader)
        }

        when (request.method) {
            JmHttpRequest.Method.GET -> okReqBuilder.get()
            JmHttpRequest.Method.POST -> {
                val formBuilder = FormBody.Builder(Charsets.UTF_8)
                for ((k, v) in request.formBody) {
                    formBuilder.add(k, v)
                }
                okReqBuilder.post(formBuilder.build())
            }
        }

        val client = if (request.followRedirects) redirectClient else noRedirectClient
        val call = client.newCall(okReqBuilder.build())

        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        try {
                            val rawBytes = resp.body.bytes()
                            val bytes = maybeDecompressBody(
                                rawBytes = rawBytes,
                                contentEncoding = resp.header("Content-Encoding"),
                            )
                            val headerMap = resp.headers.toMultimap()
                            val parsedCookies = parseSetCookies(resp.headers.values("Set-Cookie"))
                            var redirects = 0
                            var prior = resp.priorResponse
                            while (prior != null) {
                                redirects++
                                prior = prior.priorResponse
                            }
                            val result = JmHttpResponse(
                                statusCode = resp.code,
                                url = resp.request.url.toString(),
                                bodyBytes = bytes,
                                headers = headerMap,
                                cookies = parsedCookies,
                                redirectCount = redirects,
                            )
                            if (cont.isActive) {
                                cont.resume(result)
                            }
                        } catch (t: Throwable) {
                            if (cont.isActive) {
                                cont.resumeWithException(t)
                            }
                        }
                    }
                }
            })
        }
    }

    companion object {
        internal fun maybeDecompressBody(rawBytes: ByteArray, contentEncoding: String?): ByteArray {
            if (rawBytes.isEmpty()) return rawBytes
            val encoding = contentEncoding?.trim()?.lowercase().orEmpty()
            val looksLikeGzip = rawBytes.size >= 2 &&
                rawBytes[0] == 0x1F.toByte() &&
                rawBytes[1] == 0x8B.toByte()
            return when {
                encoding == "gzip" || (encoding.isEmpty() && looksLikeGzip) -> {
                    runCatching {
                        GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                    }.getOrDefault(rawBytes)
                }
                encoding == "deflate" -> {
                    runCatching {
                        InflaterInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                    }.getOrDefault(rawBytes)
                }
                else -> rawBytes
            }
        }

        internal fun parseSetCookies(setCookieHeaders: List<String>): Map<String, String> {
            if (setCookieHeaders.isEmpty()) return emptyMap()
            val result = LinkedHashMap<String, String>()
            for (header in setCookieHeaders) {
                val nameValue = header.substringBefore(';').trim()
                val eqIdx = nameValue.indexOf('=')
                if (eqIdx > 0) {
                    val name = nameValue.substring(0, eqIdx).trim()
                    val value = nameValue.substring(eqIdx + 1).trim()
                    result[name] = value
                }
            }
            return result
        }
    }
}
