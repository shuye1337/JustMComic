package com.justmcomic.jm

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

class OkHttpTransportTest {

    private fun gzipBytes(text: String): ByteArray =
        ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            bos.toByteArray()
        }

    @Test
    fun `maybeDecompressBody handles gzip and plain payloads`() {
        val rawText = """{"code":200,"data":"ok"}"""
        val gzipped = gzipBytes(rawText)

        assertEquals(rawText, String(OkHttpTransport.maybeDecompressBody(gzipped, "gzip"), Charsets.UTF_8))
        assertEquals(rawText, String(OkHttpTransport.maybeDecompressBody(gzipped, null), Charsets.UTF_8))
        assertArrayEquals(rawText.toByteArray(Charsets.UTF_8), OkHttpTransport.maybeDecompressBody(rawText.toByteArray(Charsets.UTF_8), null))
    }

    @Test
    fun `OkHttpTransport transparently decodes gzipped response even when request specifies Accept-Encoding`() = runTest {
        val expectedBody = """{"code":200,"data":"hello_gzip"}"""
        val gzipped = gzipBytes(expectedBody)

        ServerSocket(0).use { server ->
            val port = server.localPort
            val serverThread = thread {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val out = socket.getOutputStream()
                    val headers = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Encoding: gzip\r\n" +
                        "Content-Length: ${gzipped.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    out.write(gzipped)
                    out.flush()
                }
            }

            val transport = OkHttpTransport()
            val response = transport.execute(
                JmHttpRequest(
                    url = "http://127.0.0.1:$port/setting",
                    headers = JmConstants.APP_HEADERS_TEMPLATE,
                )
            )
            serverThread.join(2000)
            assertEquals(200, response.statusCode)
            assertEquals(expectedBody, response.bodyText)
        }
    }
}
