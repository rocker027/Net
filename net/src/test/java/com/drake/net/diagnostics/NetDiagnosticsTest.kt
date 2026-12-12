package com.drake.net.diagnostics

import com.drake.net.Get
import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.convert.NetConverter
import com.drake.net.exception.ConvertException
import com.drake.net.exception.NetErrorKind
import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.netFlow
import com.drake.net.netGet
import com.drake.net.netPost
import com.drake.net.request.await
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.lang.reflect.Type
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NetDiagnosticsTest {
    @get:Rule val temp = TemporaryFolder()
    private val server = MockWebServer()
    private val events = CopyOnWriteArrayList<NetEvent>()
    private val listener = NetEventListener { events.add(it) }
    private val ends get() = events.filterIsInstance<NetEvent.Finished>()
    private val original = NetConfig.diagnostics
    private val url get() = server.url("/private?account=sensitive").toString()

    @After fun stop() {
        NetConfig.diagnostics = original
        server.shutdown()
    }

    @Test fun optInIsPerRequestAndObserversCannotChangeTheResult() {
        assertNull(NetConfig.diagnostics)
        repeat(3) { server.enqueue(MockResponse().setBody("ok")) }
        NetConfig.diagnostics = listener
        val request = Net.get(url) { diagnostics = null }
        assertEquals("ok", request.execute<String>())
        assertTrue(events.isEmpty())
        request.diagnostics = NetEventListener { events.add(it); throw IllegalArgumentException("sensitive") }
        assertEquals("ok", request.execute<String>(String::class.java))
        assertEquals("ok", request.toResult<String>().getOrThrow())
        assertEquals(2, ends.map { it.id }.distinct().size)
        assertTrue(ends.all { it.error == null && it.bodyBytesRead == 2L })
    }

    @Test fun retriesHaveOneOutcomeAndPreserveTheAppsOwnEventListener() = runBlocking {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(503)) }
        server.enqueue(MockResponse().setBody("result"))
        val starts = AtomicInteger()
        val responses = AtomicInteger()
        val value = netGet<String>(url) {
            diagnostics = listener
            setClient {
                eventListener(object : EventListener() {
                    override fun callStart(call: Call) { starts.incrementAndGet() }
                    override fun responseHeadersEnd(call: Call, response: Response) { responses.incrementAndGet() }
                })
                addInterceptor(RetryInterceptor(2))
            }
        }
        assertEquals("result", value)
        assertEquals(1, starts.get())
        assertEquals(3, responses.get())
        val end = ends.single()
        assertNull(end.error)
        assertEquals(3, end.attempts)
        assertEquals(6L, end.bodyBytesRead)
        assertNotNull(end.timings.waitForHeadersMillis)
        assertNotNull(end.timings.conversionMillis)
        assertEquals(6, events.size)
        assertTrue(events.first() is NetEvent.Started)
        assertEquals(listOf(null, 503, 503), events.filterIsInstance<NetEvent.Attempt>().map { it.previousCode })
        assertEquals(NetEvent.Headers(end.id, 200, ResponseSource.NETWORK), events[4])
        assertSame(end, events.last())
        assertTrue(events.all { it.id == end.id })
    }

    @Test fun tlsAndPostAreTimedWithoutCapturingCredentialsOrPayload() = runBlocking {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val keys = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(keys.sslSocketFactory(), false)
        server.enqueue(MockResponse().setBody("sensitive response"))
        val result = netPost<String>(url, tag = "sensitive-tag") {
            diagnostics = listener
            setHeader("Authorization", "sensitive-header")
            body = "sensitive payload".toRequestBody()
            setClient { sslSocketFactory(trust.sslSocketFactory(), trust.trustManager) }
        }
        assertEquals("sensitive response", result)
        val timings = ends.single().timings
        assertNotNull(timings.dnsMillis)
        assertNotNull(timings.connectMillis)
        assertNotNull(timings.tlsMillis)
        assertNotNull(timings.waitForHeadersMillis)
        assertTrue(timings.totalMillis >= requireNotNull(timings.tlsMillis))
        for (secret in listOf("sensitive", "Authorization", "localhost", "private", "account")) {
            assertFalse(events.toString().contains(secret))
        }
    }

    @Test fun cacheValidationAndFreshCacheHitsAreDistinguishable() {
        Cache(temp.newFolder(), 1024 * 1024).use { cache ->
            server.enqueue(MockResponse().setBody("cached").setHeader("ETag", "\"v1\"")
                .setHeader("Cache-Control", "max-age=0"))
            server.enqueue(MockResponse().setResponseCode(304).setHeader("Cache-Control", "max-age=600"))
            val request = Net.get(url) {
                diagnostics = listener
                setClient { cache(cache) }
            }
            repeat(3) { assertEquals("cached", request.execute<String>()) }
            assertEquals(2, server.requestCount)
            assertEquals(listOf(ResponseSource.NETWORK, ResponseSource.REVALIDATED, ResponseSource.CACHE),
                events.filterIsInstance<NetEvent.Headers>().map { it.source })
        }
    }

    @Test fun conversionAndHttpErrorsAreDistinctFromSuccessfulRawDelivery() = runBlocking {
        server.enqueue(MockResponse().setBody("sensitive"))
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(404).setBody("raw"))
        val request = Net.get(url) { diagnostics = listener }
        assertTrue(request.toResult<Int>().isFailure)
        assertTrue(request.toResult<String>().isFailure)
        request.await<Response>().use { assertEquals("raw", it.body?.string()) }
        assertEquals(listOf(NetErrorKind.PARSE, NetErrorKind.HTTP_CLIENT, null), ends.map { it.error })
        assertEquals(0L, ends.last().bodyBytesRead)
        assertFalse(events.toString().contains("sensitive"))
    }

    @Test fun coldFlowAndDeferredCreateIndependentOperations() = runBlocking {
        repeat(3) { server.enqueue(MockResponse().setBody("ok")) }
        NetConfig.diagnostics = listener
        val flow = netFlow { netGet<String>(url) }
        repeat(2) { flow.toList() }
        assertEquals("ok", Get<String>(url).await())
        assertEquals(3, ends.map { it.id }.toSet().size)
        assertEquals(3, server.requestCount)
    }

    @Test fun reifiedTypeChecksHappenBeforeDeliveryAndCloseRejectedResponses() {
        repeat(4) { server.enqueue(MockResponse().setBody("unused")) }
        val responses = mutableListOf<Response>()
        val request = Net.get(url) {
            diagnostics = listener
            converter = object : NetConverter {
                @Suppress("UNCHECKED_CAST")
                override fun <R> onConvert(succeed: Type, response: Response): R? {
                    responses += response
                    return if (responses.size % 2 == 0) null else 1 as R
                }
            }
        }
        assertTrue(request.toResult<String>().exceptionOrNull() is ConvertException)
        assertThrows(ConvertException::class.java) { runBlocking { request.await<String>() } }
        assertThrows(ConvertException::class.java) { runBlocking { request.awaitExecute<String>() } }
        assertThrows(ConvertException::class.java) { request.execute<String>() }
        assertEquals(List(4) { NetErrorKind.PARSE }, ends.map { it.error })
        responses.forEach { assertThrows(IllegalStateException::class.java) { it.body!!.string() } }
    }

    @Test fun enqueueKeepsTheResponseReadableAndRecordsFailureOnTimeout() {
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setHeadersDelay(800, TimeUnit.MILLISECONDS))
        val request = Net.get(url) { diagnostics = listener }
        assertEquals("ok", fetch(request))
        request.setClient { callTimeout(250, TimeUnit.MILLISECONDS) }
        assertEquals("failure", fetch(request))
        assertEquals(listOf(null, NetErrorKind.TIMEOUT), ends.map { it.error })
    }

    @Test fun syncAndSuspendTimeoutEventsAgreeWithoutChangingSyncExceptions() {
        repeat(2) { server.enqueue(MockResponse().setHeadersDelay(700, TimeUnit.MILLISECONDS)) }
        val request = Net.get(url) {
            diagnostics = listener
            setClient { callTimeout(250, TimeUnit.MILLISECONDS) }
        }
        assertThrows(java.io.InterruptedIOException::class.java) { request.execute<String>() }
        assertThrows(com.drake.net.exception.NetSocketTimeoutException::class.java) {
            runBlocking { request.await<String>() }
        }
        assertEquals(listOf(NetErrorKind.TIMEOUT, NetErrorKind.TIMEOUT), ends.map { it.error })
    }

    @Test fun rejectedRouteEmitsNoAttemptAndDoesNotExposeTheValidatorMessage() {
        val previous = NetConfig.requestUrlValidator
        try {
            NetConfig.requestUrlValidator = com.drake.net.interfaces.RequestUrlValidator { error("sensitive") }
            assertThrows(IllegalStateException::class.java) {
                Net.get(url) { diagnostics = listener }.execute<String>()
            }
            assertEquals(0, server.requestCount)
            assertEquals(0, ends.single().attempts)
            assertEquals(NetErrorKind.OTHER, ends.single().error)
            assertFalse(events.toString().contains("sensitive"))
        } finally {
            NetConfig.requestUrlValidator = previous
        }
    }

    private fun fetch(request: com.drake.net.request.BaseRequest): String {
        val result = CompletableFuture<String>()
        request.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { result.complete("failure") }
            override fun onResponse(call: Call, response: Response) {
                response.use { result.complete(it.body?.string()) }
            }
        })
        return result.get(5, TimeUnit.SECONDS)
    }
}
