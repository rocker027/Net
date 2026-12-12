package com.drake.net.convert

import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.exception.NetErrorKind
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.netGet
import com.drake.net.netResult
import com.drake.net.request.await
import com.drake.net.result.NetResult
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Type

class ResponseLimitTest {
    @get:Rule val temp = TemporaryFolder()
    private val server = MockWebServer()
    private val url get() = server.url("/item").toString()
    private val original = NetConfig.maxResponseBodyBytes

    @After fun tearDown() {
        NetConfig.maxResponseBodyBytes = original
        server.shutdown()
    }

    @Test fun allWholeBodyTypesAcceptTheExactLimitAndRejectAnExtraByte() {
        val request = Net.get(url) { maxResponseBodyBytes = 4 }
        val read = listOf<() -> Any>(
            { request.execute<String>() },
            { request.execute<ByteArray>() },
            { request.execute<ByteString>() },
            { request.execute<String>(String::class.java) },
            { request.execute<ByteArray>(ByteArray::class.java) },
            { request.execute<ByteString>(ByteString::class.java) }
        )
        for (convert in read) {
            server.enqueue(MockResponse().setBody("data"))
            when (val value = convert()) {
                is ByteArray -> assertArrayEquals("data".toByteArray(), value)
                is ByteString -> assertEquals("data".encodeUtf8(), value)
                else -> assertEquals("data", value)
            }
            server.enqueue(MockResponse().setBody("data!"))
            val error = assertThrows(ResponseTooLargeException::class.java) { convert() }
            assertEquals(4L, error.limitBytes)
            assertThrows(IllegalStateException::class.java) { error.response.body!!.string() }
        }
        assertEquals(12, server.requestCount)
    }

    @Test fun chunkedBytesAreLimitedWithEitherAwaitOverload() {
        repeat(2) {
            server.enqueue(MockResponse().setChunkedBody("data", 1))
            server.enqueue(MockResponse().setChunkedBody("data!", 2))
        }
        val request = Net.get(url) { maxResponseBodyBytes = 4 }
        for (typed in listOf(false, true)) {
            fun read() = runBlocking {
                if (typed) request.await<String>(String::class.java) else request.await<String>()
            }
            assertEquals("data", read())
            assertThrows(ResponseTooLargeException::class.java) { read() }
        }
    }

    @Test fun gzipLimitAppliesAfterTransparentDecompression() {
        val text = "台".repeat(100)
        val compressed = Buffer()
        GzipSink(compressed).buffer().use { it.writeUtf8(text) }
        assertTrue(compressed.size < 299)
        repeat(2) {
            server.enqueue(MockResponse().setHeader("Content-Encoding", "gzip").setBody(compressed.clone()))
        }
        val request = Net.get(url) { maxResponseBodyBytes = 300 }
        assertEquals(text, request.execute<String>())
        request.maxResponseBodyBytes = 299
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
    }

    @Test fun countsBomAndMultibyteCharactersBeforeStringDecoding() {
        val request = Net.get(url) { maxResponseBodyBytes = 6 }
        repeat(2) { server.enqueue(MockResponse().setChunkedBody("\uFEFF台", 1)) }
        assertEquals("台", request.execute<String>())
        request.maxResponseBodyBytes = 5
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        server.enqueue(MockResponse().setHeader("Content-Type", "text/plain; charset=iso-8859-1")
            .setBody(Buffer().writeByte(0xe9)))
        request.maxResponseBodyBytes = 1
        assertEquals("é", request.execute<String>())
    }

    @Test fun globalSnapshotAndOverridesAreIndependentEvenWithReusedBuilders() {
        assertNull(original)
        repeat(6) { server.enqueue(MockResponse().setBody("data")) }
        val unlimited = Net.get(url)
        NetConfig.maxResponseBodyBytes = 3
        val request = Net.get(url) { okHttpRequest = Request.Builder() }
        val post = Net.post(url)
        NetConfig.maxResponseBodyBytes = null
        assertEquals("data", unlimited.execute<String>())
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        assertThrows(ResponseTooLargeException::class.java) { post.execute<String>() }
        request.maxResponseBodyBytes = 4
        assertEquals("data", request.execute<String>())
        request.maxResponseBodyBytes = 1
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        request.maxResponseBodyBytes = null
        assertEquals("data", request.execute<String>())
    }

    @Test fun zeroOnlyAcceptsEmptyAndNegativeIsRejectedBeforeExecution() {
        val request = Net.get(url) { maxResponseBodyBytes = 0 }
        assertThrows(IllegalArgumentException::class.java) { NetConfig.maxResponseBodyBytes = -1 }
        assertThrows(IllegalArgumentException::class.java) { request.maxResponseBodyBytes = -1 }
        assertNull(NetConfig.maxResponseBodyBytes)
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setBody(""))
        server.enqueue(MockResponse().setChunkedBody("a", 1))
        assertEquals("", request.execute<String>())
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
    }

    @Test fun noPreReadForRawResponseDownloadOrAppOwnedConversion() {
        NetConfig.maxResponseBodyBytes = 1
        repeat(3) { server.enqueue(MockResponse().setBody("complete")) }
        Net.get(url).execute<Response>().use { assertEquals("complete", it.body!!.string()) }
        val file = Net.get(url) { setDownloadDir(temp.newFolder()) }.execute<File>()
        assertEquals("complete", file.readText())
        val custom = Net.get(url) {
            converter = object : NetConverter {
                @Suppress("UNCHECKED_CAST")
                override fun <R> onConvert(succeed: Type, response: Response): R =
                    response.body!!.string() as R
            }
        }
        assertEquals("complete", custom.execute<String>())
    }

    @Test fun cacheHitsUseTheCurrentReadersLimitAndRedirectsKeepIt() {
        Cache(temp.newFolder(), 1024 * 1024).use { cache ->
            server.enqueue(MockResponse().setBody("data").setHeader("Cache-Control", "max-age=600"))
            val request = Net.get(url) { setClient { cache(cache) } }
            assertEquals("data", request.execute<String>())
            request.maxResponseBodyBytes = 3
            assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
            assertEquals(1, server.requestCount)
        }
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/redirected"))
        server.enqueue(MockResponse().setBody("data"))
        val follow = Net.get(url) { maxResponseBodyBytes = 3 }
        assertThrows(ResponseTooLargeException::class.java) { follow.execute<String>() }
        assertEquals(3, server.requestCount)
    }

    @Test fun anExplicitOptOutSurvivesLaterGlobalChangesAndReusingTheRequest() {
        NetConfig.maxResponseBodyBytes = 2
        val optOut = Net.get(url) { maxResponseBodyBytes = null }
        val inherited = Net.get(url)
        NetConfig.maxResponseBodyBytes = 1
        repeat(3) { server.enqueue(MockResponse().setBody("ok")) }
        assertEquals("ok", optOut.execute<String>())
        assertEquals("ok", inherited.execute<String>())
        assertThrows(ResponseTooLargeException::class.java) { Net.get(url).execute<String>() }
    }

    @Test fun failurePreservesCauseStatusAndDoesNotRetry() = runBlocking {
        server.enqueue(MockResponse().setChunkedBody("item", 1))
        val finished = mutableListOf<NetEvent.Finished>()
        val result = netResult {
            netGet<String>(url) {
                maxResponseBodyBytes = 3
                diagnostics = NetEventListener { if (it is NetEvent.Finished) finished += it }
                setClient { addInterceptor(RetryInterceptor(3)) }
            }
        }
        val failure = (result as NetResult.Failure).error
        assertTrue(failure.cause is ResponseTooLargeException)
        assertEquals(200, failure.httpCode)
        assertEquals(NetErrorKind.PARSE, failure.kind)
        assertEquals(failure.kind, finished.single().error)
        assertTrue(finished.single().responseTooLarge)
        assertEquals(1, server.requestCount)
    }
}
