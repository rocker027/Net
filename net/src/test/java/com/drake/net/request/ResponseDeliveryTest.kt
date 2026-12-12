package com.drake.net.request

import com.drake.net.Net
import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.exception.NetErrorKind
import com.drake.net.netGet
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.transform.transform
import com.drake.net.utils.fastest
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

class ResponseDeliveryTest {
    private class Caller : CoroutineDispatcher() {
        private val pending = LinkedBlockingQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.add(block) }
        fun next() = requireNotNull(pending.poll(5, TimeUnit.SECONDS)) { "未收到呼叫端的恢復事件" }
    }

    private class TrackedBody : ResponseBody() {
        val closes = AtomicInteger()
        private val tracked = object : ForwardingSource(Buffer().writeUtf8("ok")) {
            override fun close() {
                closes.incrementAndGet()
                super.close()
            }
        }.buffer()
        override fun source() = tracked
        override fun contentType() = null
        override fun contentLength() = 2L
    }

    @Test fun cancellationWhileReturningRawResponseClosesUndeliveredBody() =
        deliver(cancelPending = true, streaming = true)

    @Test fun successfulCallerOwnsTheRawResponse() =
        deliver(cancelPending = false, streaming = true)

    @Test fun convertedBodyIsAlreadyClosedBeforeCancellation() =
        deliver(cancelPending = true, streaming = false)

    @Test fun cancelledReifiedAwaitClosesUndeliveredResponse() =
        deliver(true, true) { url, configure -> Net.get(url, block = configure).await() }

    @Test fun cancelledTypedAwaitClosesUndeliveredResponse() =
        deliver(true, true) { url, configure -> Net.get(url, block = configure).await(Response::class.java) }

    @Test fun bothAwaitOverloadsTransferReadableResponsesToTheCaller() {
        deliver(false, true) { url, configure -> Net.get(url, block = configure).await() }
        deliver(false, true) { url, configure -> Net.get(url, block = configure).await(Response::class.java) }
    }

    @Test fun cancellingBeforeDeliveryReleasesTheConnectionForTheNextRequest() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("first"))
            server.enqueue(MockResponse().setBody("second"))
            val url = server.url("/delivery").toString()
            val client = OkHttpClient.Builder().toNetOkhttp().build()
            val caller = Caller()
            val scope = CoroutineScope(caller + SupervisorJob())
            try {
                val task = scope.async { Net.get(url) { okHttpClient = client }.await<Response>().use { fail() } }
                caller.next().run()
                val resume = caller.next()
                task.cancel()
                resume.run()
                assertTrue(task.isCancelled)
                assertEquals("second", Net.get(url) { okHttpClient = client }.execute<String>())
                assertEquals(0, server.takeRequest(2, TimeUnit.SECONDS)?.sequenceNumber)
                assertEquals(1, server.takeRequest(2, TimeUnit.SECONDS)?.sequenceNumber)
            } finally {
                scope.cancel()
                client.connectionPool.evictAll()
            }
        }
    }

    @Test fun cancellationAfterSelectionClosesOnlyTheUndeliveredWinner() =
        cancelAfterSelection { sources, group -> fastest(sources, group) }

    @Test fun cancellationAfterTransformationClosesTheUndeliveredResponse() =
        cancelAfterSelection { sources, group ->
            fastest(sources.map { it.transform { response -> response.newBuilder().build() } }, group)
        }

    @Test fun cancellationAfterSelectionClosesTheUndeliveredStream() =
        cancelAfterSelection { sources, group ->
            fastest(sources.map { it.transform { response -> requireNotNull(response.body) } }, group)
        }

    private fun cancelAfterSelection(select: suspend (List<Deferred<Response>>, Any) -> Closeable) {
        val caller = Caller()
        val scope = CoroutineScope(caller + SupervisorJob())
        val group = Any()
        val raw = TrackedBody()
        val source = CompletableDeferred<Response>()
        val slow = CompletableDeferred<Response>()
        val winner = Net.get("https://example.test/winner") {
            okHttpClient = trackedClient(raw)
            setGroup(group)
        }.execute<Response>()
        var delivered = false
        val task = scope.async { select(listOf(source, slow), group).use { delivered = true } }
        try {
            // 先讓 fastest 等待候選，等勝出結果已排入呼叫端佇列才取消。
            caller.next().run()
            source.complete(winner)
            val resume = caller.next()
            assertEquals(1, Net.getRequestByGroup(group).size)
            assertEquals(0, raw.closes.get())
            task.cancel()
            resume.run()
            while (!task.isCompleted) caller.next().run()
            assertTrue(task.isCancelled)
            assertFalse(delivered)
            assertFalse(source.isCancelled)
            assertTrue(slow.isActive)
            assertEquals(1, raw.closes.get())
            assertTrue(Net.getRequestByGroup(group).isEmpty())
        } finally {
            scope.cancel()
            slow.cancel()
            winner.close()
        }
    }

    private fun trackedClient(raw: TrackedBody) =
        OkHttpClient.Builder().toNetOkhttp().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(raw).build()
        }.build()

    private fun deliver(
        cancelPending: Boolean,
        streaming: Boolean,
        fetch: suspend (String, UrlRequest.() -> Unit) -> Response = { url, configure ->
            netGet(url, block = configure)
        }
    ) {
        val caller = Caller()
        val scope = CoroutineScope(caller + SupervisorJob())
        val group = Any()
        val raw = TrackedBody()
        val client = trackedClient(raw)
        val events = mutableListOf<NetEvent>()
        val configure: UrlRequest.() -> Unit = {
            okHttpClient = client
            setGroup(group)
            diagnostics = NetEventListener { events.add(it) }
        }
        val task = scope.async {
            val url = "https://example.test/pending"
            if (streaming) fetch(url, configure).use { it.body?.string() }
            else netGet<String>(url, block = configure)
        }
        try {
            caller.next().run()
            // IO 已完成，呼叫端尚未接手回應。在這個確切時點取消。
            val resume = caller.next()
            assertTrue(events.none { it is NetEvent.Finished })
            assertEquals(if (streaming) 0 else 1, raw.closes.get())
            if (cancelPending) task.cancel()
            resume.run()
            assertTrue(task.isCompleted)
            assertEquals(cancelPending, task.isCancelled)
            assertEquals(
                if (cancelPending) NetErrorKind.CANCELLATION else null,
                events.filterIsInstance<NetEvent.Finished>().single().error
            )
            if (!cancelPending) assertEquals("ok", runBlocking { task.await() })
            assertEquals(1, raw.closes.get())
            assertTrue(Net.getRequestByGroup(group).isEmpty())
        } finally {
            scope.cancel()
            raw.close()
        }
    }
}
