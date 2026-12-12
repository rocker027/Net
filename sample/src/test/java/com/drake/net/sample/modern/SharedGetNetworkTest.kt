package com.drake.net.sample.modern

import android.app.Application
import com.drake.net.netGet
import com.drake.net.okhttp.toNetOkhttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class SharedGetNetworkTest {
    private val server = MockWebServer()
    private val canceledCalls = AtomicInteger()
    private val client = OkHttpClient.Builder().toNetOkhttp()
        .eventListener(object : EventListener() {
            override fun canceled(call: Call) { canceledCalls.incrementAndGet() }
        }).build()
    private val query by lazy { SharedGetRepository.Query(server.url("/catalog").toString(), "zh-TW", 1) }

    @After fun shutdown() {
        client.connectionPool.evictAll()
        server.shutdown()
    }

    private suspend fun read(key: SharedGetRepository.Query) = netGet<String>(key.endpoint) {
        okHttpClient = client
        param("page", key.page)
        setHeader("Accept-Language", key.language)
    }

    /** 伺服器確認所有預期的請求已抵達才放行，避免依賴網路速度湊出重疊。 */
    private class Barrier(private val expected: Int) : Dispatcher() {
        val arrived = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val count = AtomicInteger()

        override fun dispatch(request: RecordedRequest): MockResponse {
            if (count.incrementAndGet() == expected) arrived.complete(Unit)
            check(release.await(15, TimeUnit.SECONDS))
            return MockResponse().setHeader("Cache-Control", "no-store")
                .setHeadersDelay(20, TimeUnit.MILLISECONDS).setBody("catalog")
        }
    }

    @Test fun onlyTheFinalReaderCancelsThePhysicalCallAndAReplacementCanStart() = runBlocking {
        val barrier = Barrier(1)
        server.dispatcher = barrier
        val repository = SharedGetRepository(this, ::read)
        val session = repository.startSession()
        val readers = List(10) {
            async(start = CoroutineStart.UNDISPATCHED) { repository.load(session, query) }
        }
        try {
            withTimeout(10_000) {
                barrier.arrived.await()
                readers.dropLast(1).forEach { it.cancelAndJoin() }
                assertEquals(0, canceledCalls.get())
                readers.last().cancelAndJoin()
                assertEquals(1, canceledCalls.get())
                assertEquals(1, server.requestCount)
            }
        } finally {
            barrier.release.countDown()
        }
        repeat(2) { assertEquals("catalog", repository.load(session, query)) }
        assertEquals(3, server.requestCount)
    }

    @Test fun compareEquivalentOverlappingGetsWithAndWithoutSharing() = runBlocking {
        // 第 0 輪熱身。其餘六輪交錯順序，只檢查請求、交付及取消數量，不把速度寫成門檻。
        for (cancel in listOf(0, 9)) {
            for (round in 0..6) {
                val first = round % 2 == 1
                for (share in listOf(first, !first)) {
                    withTimeout(10_000) { batch(round, cancel, share) }
                }
            }
        }
    }

    private suspend fun batch(round: Int, cancel: Int, share: Boolean) = coroutineScope {
        val expected = if (share) 1 else 10
        val barrier = Barrier(expected)
        server.dispatcher = barrier
        val start = CompletableDeferred<Unit>()
        val before = server.requestCount
        val cancellations = canceledCalls.get()
        val repository = SharedGetRepository(this) { key -> start.await(); read(key) }
        val session = repository.startSession()
        val readers = List(10) {
            async(start = CoroutineStart.UNDISPATCHED) {
                if (share) repository.load(session, query) else {
                    start.await()
                    read(query)
                }
            }
        }
        val begin = System.nanoTime()
        start.complete(Unit)
        try {
            barrier.arrived.await()
            val leaving = readers.take(cancel)
            leaving.forEach { it.cancel() }
            leaving.joinAll()
            assertTrue(leaving.all { it.isCancelled })
        } finally {
            barrier.release.countDown()
        }
        val delivered = readers.drop(cancel).awaitAll()
        val micros = (System.nanoTime() - begin) / 1_000
        val requests = server.requestCount - before
        val canceled = canceledCalls.get() - cancellations
        assertEquals(List(10 - cancel) { "catalog" }, delivered)
        assertEquals(expected, requests)
        assertEquals(expected, barrier.count.get())
        assertEquals(if (share) 0 else cancel, canceled)
        repeat(expected) {
            val sent = requireNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            assertEquals("GET", sent.method)
            assertEquals("/catalog?page=1", sent.path)
            assertEquals("zh-TW", sent.getHeader("Accept-Language"))
        }
        println("NET_SHARED_GET round=$round cancel=$cancel share=$share requests=$requests " +
            "delivered=${delivered.size} canceledCalls=$canceled micros=$micros")
    }
}
