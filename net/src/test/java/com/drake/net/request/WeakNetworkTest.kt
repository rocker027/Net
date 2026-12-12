package com.drake.net.request

import com.drake.net.Net
import com.drake.net.exception.NetErrorKind
import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.netGet
import com.drake.net.netResult
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.result.NetResult
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.NANOSECONDS
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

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

    private suspend fun load(timeoutMillis: Long = 4000, listener: EventListener = EventListener.NONE) = netResult {
        netGet<String>(server.url("/retry").toString()) {
            setGroup(group)
            okHttpClient = client.newBuilder().eventListener(listener).callTimeout(timeoutMillis, MILLISECONDS).build()
        }
    }

    private class CallClock : EventListener() {
        val starts = AtomicInteger()
        val cancellation = CompletableFuture<Long>()
        @Volatile private var started = 0L

        override fun callStart(call: Call) {
            starts.incrementAndGet()
            started = System.nanoTime()
        }

        override fun canceled(call: Call) {
            cancellation.complete(elapsedMillis())
        }

        fun elapsedMillis() = NANOSECONDS.toMillis(System.nanoTime() - started)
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

    private fun enqueueDelayedRecovery() {
        // 每次都小於 650ms，合計 860ms。每次重新計時的錯誤實作會打到第四次並成功。
        for (delay in listOf(150L, 150L, 560L)) server.enqueue(busy().setHeadersDelay(delay, MILLISECONDS))
        server.enqueue(MockResponse().setBody("recovered"))
    }

    @Test fun callTimeoutCoversAllAttemptsAndIsNotUserCancellation() = runBlocking {
        enqueueDelayedRecovery()
        val clock = CallClock()
        val result = load(650, clock)
        val delivered = clock.elapsedMillis()
        assertEquals(NetErrorKind.TIMEOUT, (result as NetResult.Failure).error.kind)
        val canceled = clock.cancellation.get(2, SECONDS)
        println("NET_BUDGET timeout=650 canceled=$canceled delivered=$delivered requests=${server.requestCount}")
        assertEquals(1, clock.starts.get())
        // 真實 socket 由 OkHttp watchdog 取消，另留排程與協程回程時間，仍早於三次完整等待。
        assertTrue("canceled=${canceled}ms", canceled in 640..750)
        assertTrue("delivered=${delivered}ms", delivered in 640..800)
        assertEquals(3, server.requestCount)
        assertTrue(Net.getRequestByGroup(group).isEmpty())
    }

    @Test fun theSameThree503sRecoverWhenTheCallBudgetIsSufficient() = runBlocking {
        enqueueDelayedRecovery()
        val clock = CallClock()
        assertEquals("recovered", load(1800, clock).getOrThrow())
        val elapsed = clock.elapsedMillis()
        println("NET_BUDGET timeout=1800 delivered=$elapsed requests=${server.requestCount}")
        assertEquals(1, clock.starts.get())
        assertEquals(4, server.requestCount)
        assertFalse(clock.cancellation.isDone)
        assertTrue("elapsed=${elapsed}ms", elapsed in 850..1800)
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
