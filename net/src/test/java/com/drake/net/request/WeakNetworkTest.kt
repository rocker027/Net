package com.drake.net.request

import com.drake.net.Net
import com.drake.net.exception.NetErrorKind
import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.netGet
import com.drake.net.netResult
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.result.NetResult
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

/** 真實的 loopback socket。先決定回應順序，僅總逾時案例依賴時鐘。 */
class WeakNetworkTest {
    private val server = MockWebServer()
    private val group = Any()
    private val client = OkHttpClient.Builder().toNetOkhttp()
        .addInterceptor(RetryInterceptor(3)).build()

    @Before fun start() = server.start()

    @After fun stop() {
        client.connectionPool.evictAll()
        server.shutdown()
    }

    private suspend fun load(timeoutMillis: Long = 4000): NetResult<String> = netResult {
        netGet<String>(server.url("/retry").toString()) {
            setGroup(group)
            okHttpClient = client.newBuilder().callTimeout(timeoutMillis, MILLISECONDS).build()
        }
    }

    private fun busy() = MockResponse().setResponseCode(503).setBody("busy")

    @Test fun delayed503ThenSuccessOnlyReplaysUntilRecovery() = runBlocking {
        server.enqueue(busy().setHeadersDelay(50, MILLISECONDS))
        server.enqueue(MockResponse().setBody("ok"))
        assertEquals("ok", load().getOrThrow())
        assertEquals(2, server.requestCount)
        assertTrue(Net.getRequestByGroup(group).isEmpty())
    }

    @Test fun threeRetriesMeanAtMostFourAttempts() = runBlocking {
        repeat(4) { server.enqueue(busy()) }
        server.enqueue(MockResponse().setBody("not reached"))
        assertEquals(503, (load() as NetResult.Failure).error.httpCode)
        assertEquals(4, server.requestCount)
    }

    @Test fun retryAfterStopsTheInterceptorEvenWhenNotANumber() = runBlocking {
        for (value in listOf("2", "unavailable")) {
            server.enqueue(busy().setHeader("Retry-After", value))
            assertEquals(503, (load() as NetResult.Failure).error.httpCode)
        }
        assertEquals(2, server.requestCount)
    }

    @Test fun callTimeoutCoversAllAttemptsAndIsNotUserCancellation() = runBlocking {
        server.enqueue(busy().setHeadersDelay(120, MILLISECONDS))
        server.enqueue(busy().setHeadersDelay(120, MILLISECONDS))
        server.enqueue(busy().setHeadersDelay(1600, MILLISECONDS))
        server.enqueue(MockResponse().setBody("not reached"))
        val started = System.nanoTime()
        val result = load(650)
        val elapsed = MILLISECONDS.convert(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS)
        assertEquals(NetErrorKind.TIMEOUT, (result as NetResult.Failure).error.kind)
        assertTrue("elapsed=${elapsed}ms", elapsed in 500..1200)
        assertEquals(3, server.requestCount)
        assertTrue(Net.getRequestByGroup(group).isEmpty())
    }

    @Test fun callTimeoutDuringBodyReadIsNotAParseFailure() = runBlocking {
        server.enqueue(MockResponse().setBody("later").setBodyDelay(1200, MILLISECONDS))
        val failure = (load(400) as NetResult.Failure).error
        assertEquals(NetErrorKind.TIMEOUT, failure.kind)
        assertEquals(1, server.requestCount)
        assertTrue(Net.getRequestByGroup(group).isEmpty())
    }

    @Test fun cancellingWhileWaitingForRetryHeadersStopsTheCall() = runBlocking {
        server.enqueue(busy())
        server.enqueue(busy().setHeadersDelay(800, MILLISECONDS))
        val task = async(Dispatchers.Default) { load() }
        repeat(2) { assertNotNull(server.takeRequest(2, SECONDS)) }
        task.cancelAndJoin()
        assertTrue(task.isCancelled)
        assertEquals(2, server.requestCount)
        assertTrue(Net.getRequestByGroup(group).isEmpty())
    }
}
