package com.drake.net.interceptor

import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.body.peekBytes
import com.drake.net.exception.NetException
import com.drake.net.interfaces.SilentNetErrorHandler
import com.drake.net.log.LogRecorder
import com.drake.net.request.MediaConst
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class LogPrivacyTest {
    private val initialDebug = NetConfig.debug
    private val initialRecording = LogRecorder.enabled
    private val marker = "synthetic-privacy-marker"
    private val url = "https://example.test/$marker?color=$marker"
    private val request = Request.Builder().url(url).build()

    @After fun restore() {
        NetConfig.debug = initialDebug
        LogRecorder.enabled = initialRecording
    }

    @Test fun debugIsOptIn() {
        assertFalse(NetConfig.debug)
    }

    @Test fun exceptionMessagesAndCausesNeverAppearInDebugLog() {
        NetConfig.debug = true
        val failure = NetException(request, marker, IOException(marker))
        SilentNetErrorHandler.onError(failure)
        Net.debug(failure)
        val entries = ShadowLog.getLogsForTag(NetConfig.TAG)
        assertTrue(entries.any { it.msg.contains("NetException") })
        assertFalse(entries.any { it.msg.contains(marker) })
    }

    @Test fun directDebugDoesNotFormatRawRequestObjectsOrStrings() {
        NetConfig.debug = true
        Net.debug(request.newBuilder().header("Authorization", marker).build())
        Net.debug("token=$marker")
        Net.debug(object { override fun toString(): String = error("must not format arbitrary objects") })
        val entries = ShadowLog.getLogsForTag(NetConfig.TAG)
        assertTrue(entries.isNotEmpty())
        assertFalse(entries.any { it.msg.contains(marker) })
    }

    @Test fun unknownMethodsAndNonHttpsLocationsCannotLeakThroughTheLegacyRecorder() {
        LogRecorder.enabled = true
        for ((address, masked) in listOf("HTTP://example.test/$marker" to "http://…", "custom:$marker" to "…")) {
            val id = LogRecorder.generateId()
            LogRecorder.recordRequest(id = id, url = address, method = marker, headers = emptyMap(), body = marker)
            val entries = ShadowLog.getLogs().filter { it.tag.contains(id) }
            assertTrue(entries.any { it.msg == "OTHER" })
            assertTrue(entries.any { it.msg == masked })
            assertFalse(entries.any { it.msg.contains(marker) || it.tag.contains(marker) })
        }
    }

    @Test fun recorderRedactsBothDirectionsAndExceptionPayloads() {
        LogRecorder.enabled = true
        val id = LogRecorder.generateId()
        val headers = mapOf("aUtHorIzAtioN" to listOf(marker), "Cookie" to listOf(marker),
            "set-cookie" to listOf(marker), "X-Custom" to listOf(marker))
        val now = System.currentTimeMillis()
        LogRecorder.recordRequest(id, url, "POST", headers, marker)
        LogRecorder.recordResponse(id, now, 200, headers, marker)
        LogRecorder.recordException(id, now, 400, marker, marker)
        val entries = ShadowLog.getLogs().filter { it.tag.contains(id) }
        assertTrue(entries.any { it.msg == "POST" })
        assertFalse(entries.any { it.msg.contains(marker) })
    }

    @Test fun disabledRecorderDoesNotTouchEitherBody() {
        LogRecorder.enabled = false
        var previews = 0
        val logger = object : LogRecordInterceptor(true) {
            override fun getRequestLog(request: Request): String? { previews++; return null }
            override fun getResponseLog(response: Response): String? { previews++; return null }
        }
        fixtureClient(logger, "ok".toResponseBody()).newCall(request).execute().close()
        assertEquals(0, previews)
    }

    @Test fun previewFailureClosesResponseAndPreservesTheFailure() {
        LogRecorder.enabled = true
        val failure = IOException("preview interrupted")
        val logger = object : LogRecordInterceptor(true) {
            override fun getResponseLog(response: Response): String = throw failure
        }
        var closed = false
        val body = object : ResponseBody() {
            override fun contentType() = MediaConst.JSON
            override fun contentLength() = 2L
            override fun source() = okio.Buffer().writeUtf8("{}")
            override fun close() { closed = true }
        }
        val call = fixtureClient(logger, body).newCall(request)
        assertSame(failure, assertThrows(IOException::class.java) { call.execute() })
        assertTrue(closed)
    }

    @Test fun multipartPreviewHonorsOneTotalBudget() {
        val logger = object : LogRecordInterceptor(true, requestByteCount = 1) {
            fun preview(request: Request) = getRequestLog(request)
        }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("field", marker).addFormDataPart("other", marker).build()
        assertTrue(logger.preview(request.newBuilder().post(form).build()).orEmpty().toByteArray().size <= 1)
    }

    @Test fun limitedRequestPreviewDoesNotBufferTheEntireUpload() {
        var maxBuffered = 0L
        var writes = 0
        val body = object : RequestBody() {
            override fun contentType() = MediaConst.JSON
            override fun writeTo(sink: BufferedSink) {
                repeat(16) {
                    writes++
                    sink.write(ByteArray(8192))
                    maxBuffered = maxOf(maxBuffered, sink.buffer.size)
                }
            }
        }
        assertEquals(1, body.peekBytes(1).size)
        assertTrue("buffered $maxBuffered bytes", maxBuffered <= 8192L)
        assertEquals(1, writes)
        assertEquals(0, body.peekBytes(0).size)
        assertEquals(1, writes)
    }

    private fun fixtureClient(logger: Interceptor, body: ResponseBody) = OkHttpClient.Builder()
        .addInterceptor(logger)
        .addInterceptor { chain ->
            Response.Builder().protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .request(chain.request()).body(body).build()
        }.build()
}
