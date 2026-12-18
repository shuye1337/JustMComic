package com.justmcomic.app

import com.justmcomic.app.ui.components.JmErrorMapper
import com.justmcomic.jm.JmAuthExpiredException
import com.justmcomic.jm.JmMissingContentException
import com.justmcomic.jm.JmRetryExhaustedException
import com.justmcomic.jm.RetryAttemptError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class JmErrorMapperTest {

    @Test
    fun `maps JmAuthExpiredException and JmMissingContentException flags accurately`() {
        val authInfo = JmErrorMapper.map(JmAuthExpiredException("expired"))
        assertTrue(authInfo.isAuthExpired)
        assertFalse(authInfo.isMissingContent)

        val missingInfo = JmErrorMapper.map(JmMissingContentException(jmId = "427413", message = "not found"))
        assertTrue(missingInfo.isMissingContent)
        assertFalse(missingInfo.isAuthExpired)
    }

    @Test
    fun `maps JmRetryExhaustedException with attempt count and cause`() {
        val retryErr = JmRetryExhaustedException(
            message = "all failed",
            errors = listOf(
                RetryAttemptError("d1.test", "https://d1.test/album", 0, IOException("timeout")),
                RetryAttemptError("d2.test", "https://d2.test/album", 1, IOException("reset")),
            ),
        )
        val mapped = JmErrorMapper.map(retryErr)
        assertTrue(mapped.message.contains("2"))
        assertTrue(mapped.message.contains("reset"))
    }
}
