package com.justmcomic.jm

/**
 * Base exception for all errors thrown by the JMComic Kotlin library.
 */
open class JmException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Thrown when an HTTP or API response violates expected status or payload contracts.
 */
open class JmResponseException(
    message: String,
    val httpCode: Int? = null,
    val url: String? = null,
    val responseBody: String? = null,
    cause: Throwable? = null,
) : JmException(message, cause)

/**
 * Thrown when HTML regex or DOM parsing fails to extract an expected field.
 */
class JmParseException(
    message: String,
    val pattern: String? = null,
    val rawText: String? = null,
    cause: Throwable? = null,
) : JmException(message, cause)

/**
 * Thrown when JSON parsing fails on a response body.
 */
class JmJsonException(
    message: String,
    httpCode: Int? = null,
    url: String? = null,
    responseBody: String? = null,
    cause: Throwable? = null,
) : JmResponseException(message, httpCode, url, responseBody, cause)

/**
 * Thrown when the requested album or photo does not exist or requires login.
 */
class JmMissingContentException(
    val jmId: String,
    message: String,
    httpCode: Int? = null,
    url: String? = null,
    responseBody: String? = null,
) : JmResponseException(message, httpCode, url, responseBody)

/**
 * Thrown when the session is unauthenticated or expired (HTTP 401 auth_fail or redirected to /login).
 */
class JmAuthExpiredException(
    message: String,
    httpCode: Int? = null,
    url: String? = null,
    responseBody: String? = null,
) : JmResponseException(message, httpCode, url, responseBody)

/**
 * Record of a single failed attempt inside [JmRetryExhaustedException].
 */
data class RetryAttemptError(
    val domain: String?,
    val url: String,
    val retryIndex: Int,
    val error: Throwable,
)

/**
 * Thrown when a request exhausts all retry attempts across candidate domains.
 */
class JmRetryExhaustedException(
    message: String,
    val errors: List<RetryAttemptError>,
) : JmException(
    buildMessage(message, errors),
    errors.lastOrNull()?.error,
) {
    companion object {
        private fun buildMessage(base: String, errors: List<RetryAttemptError>): String {
            if (errors.isEmpty()) return base
            val details = errors.mapIndexed { idx, item ->
                val loc = item.url.ifEmpty { item.domain ?: "unknown" }
                "  ${idx + 1}. $loc, retry=${item.retryIndex}: " +
                    "${item.error::class.simpleName}: ${item.error.message}"
            }.joinToString("\n")
            return "$base\n失败详情:\n$details"
        }
    }
}
