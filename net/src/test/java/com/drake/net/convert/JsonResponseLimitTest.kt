package com.drake.net.convert

import android.view.View
import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.R
import com.drake.net.component.Progress
import com.drake.net.exception.NetErrorKind
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.interfaces.NetErrorHandler
import com.drake.net.interfaces.ProgressListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.lang.reflect.Type

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class JsonResponseLimitTest {
    private val server = MockWebServer()
    private val payload = """{"code":"0"}"""
    private var parsed = 0
    private data class Item(val json: String)
    private val decoder = object : JSONConvert() {
        @Suppress("UNCHECKED_CAST")
        override fun <R> String.parseBody(succeed: Type): R {
            parsed++
            return Item(this) as R
        }
    }
    private val request by lazy {
        Net.get(server.url("/item").toString()) {
            maxResponseBodyBytes = payload.length.toLong()
            converter = decoder
        }
    }

    @After fun tearDown() { server.shutdown() }

    @Test fun parseOnceAtLimitNeverOnOverflowOrAfterDefaultReaderRejects() {
        for (typed in listOf(false, true)) {
            server.enqueue(MockResponse().setBody(payload))
            server.enqueue(MockResponse().setChunkedBody("$payload ", 2))
            server.enqueue(MockResponse().setBody("$payload "))
            fun read() = if (typed) request.execute<Item>(Item::class.java) else request.execute<Item>()
            assertEquals(Item(payload), read())
            assertThrows(ResponseTooLargeException::class.java) { read() }
            assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        }
        assertEquals(2, parsed)
    }

    @Test fun originalHttpErrorsWinWithoutParsingTheirBodies() {
        for ((code, kind) in listOf(401 to NetErrorKind.HTTP_CLIENT, 503 to NetErrorKind.HTTP_SERVER)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("$payload "))
            val error = requireNotNull(request.toResult<Item>().exceptionOrNull())
            assertEquals(kind, NetErrorKind.of(error))
        }
        assertEquals(0, parsed)
    }

    @Test fun observingProgressDoesNotLetAWholeReadBypassTheLimit() {
        var received = false
        request.addDownloadListener(object : ProgressListener(0) {
            override fun onProgress(p: Progress) { received = true }
        })
        server.enqueue(MockResponse().setChunkedBody("$payload ", 2))
        assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        assertTrue(received)
        assertEquals(0, parsed)
    }

    @Test fun legacyStateHandlerShowsLocalRejectionWithoutResponseContent() {
        NetConfig.app = RuntimeEnvironment.getApplication()
        server.enqueue(MockResponse().setBody("private response"))
        val error = assertThrows(ResponseTooLargeException::class.java) { request.execute<String>() }
        NetErrorHandler.DEFAULT.onStateError(error, View(NetConfig.app))
        assertEquals(NetConfig.app.getString(R.string.net_response_too_large), ShadowToast.getTextOfLatestToast())
    }
}
