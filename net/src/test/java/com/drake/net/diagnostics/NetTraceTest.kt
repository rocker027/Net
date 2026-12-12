package com.drake.net.diagnostics

import com.drake.net.exception.NetErrorKind
import com.drake.net.request.Method
import kotlinx.coroutines.CancellationException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class NetTraceTest {
    private val events = CopyOnWriteArrayList<NetEvent>()
    private val trace = NetTrace({ events.add(it) }, Method.GET)

    @Test fun finishIsSingleEvenWhenCalledConcurrently() {
        trace.attempt()
        val start = CountDownLatch(1)
        val racers = List(8) {
            thread {
                start.await()
                trace.finish(CancellationException("sensitive"))
            }
        }
        start.countDown()
        racers.forEach { it.join() }
        trace.finish()
        trace.attempt(503)
        val end = events.filterIsInstance<NetEvent.Finished>().single()
        assertEquals(NetErrorKind.CANCELLATION, end.error)
        assertEquals(3, events.size)
        assertFalse(events.toString().contains("sensitive"))
    }

    @Test fun conditionalCacheIsDistinctFromANewNetworkRepresentation() {
        val request = Request.Builder().url("https://example.test/private?opaque=synthetic").build()
        fun response(code: Int) = Response.Builder()
            .request(request).protocol(Protocol.HTTP_1_1).code(code).message("private").build()
        val cached = response(200)
        trace.headers(cached)
        trace.headers(cached.newBuilder().cacheResponse(cached).build())
        trace.headers(cached.newBuilder().cacheResponse(cached).networkResponse(response(304)).build())
        trace.headers(cached.newBuilder().cacheResponse(cached).networkResponse(response(200)).build())
        assertEquals(
            listOf(ResponseSource.UNKNOWN, ResponseSource.CACHE, ResponseSource.REVALIDATED, ResponseSource.NETWORK),
            events.filterIsInstance<NetEvent.Headers>().map { it.source }
        )
        assertFalse(events.toString().contains("private"))
    }

    @Test fun receiverFailuresDoNotChangeTheTrace() {
        val throwing = NetTrace({ events.add(it); error("observer") }, Method.GET)
        throwing.attempt()
        throwing.attempt(503)
        throwing.finish()
        val end = events.filterIsInstance<NetEvent.Finished>().single()
        assertNull(end.error)
        assertEquals(2, end.attempts)
    }
}
