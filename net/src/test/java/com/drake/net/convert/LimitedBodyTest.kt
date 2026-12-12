package com.drake.net.convert

import com.drake.net.Net
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.response.convert
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.*
import org.junit.Test

class LimitedBodyTest {
    private class Body(private val size: Long, val data: Buffer = Buffer().writeUtf8("1234567890")) : ResponseBody() {
        var closed = false
        private val input = object : BufferedSource by data {
            override fun read(sink: Buffer, byteCount: Long) = data.read(sink, minOf(byteCount, 2))
            override fun close() { closed = true }
        }
        override fun source() = input
        override fun contentLength() = size
        override fun contentType() = null
    }

    private fun response(body: Body, limit: Long = 4): Response {
        val request = Net.get("https://example.test/data") { maxResponseBodyBytes = limit }
        return Response.Builder()
            .request(request.buildRequest()).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body(body).build()
    }

    @Test fun declaredOversizeIsRejectedWithoutReadingEvenForDirectDefaultConversion() {
        for (direct in listOf(false, true)) {
            val body = Body(10)
            val input = response(body)
            assertThrows(ResponseTooLargeException::class.java) {
                if (direct) NetConverter.onConvert<ByteArray>(ByteArray::class.java, input)
                else input.convert<ByteArray>()
            }
            assertEquals(10L, body.data.size)
            assertTrue(body.closed)
        }
    }

    @Test fun unknownOrMisstatedLengthStopsOnTheFirstExtraByteAcrossReads() {
        for (declared in listOf(-1L, 0L, 4L)) {
            val body = Body(declared)
            val input = response(body)
            assertThrows(ResponseTooLargeException::class.java) { input.convert<ByteArray>() }
            assertEquals(5L, body.data.size)
            assertTrue(body.closed)
        }
    }

    @Test fun largeLimitsDoNotOverflowTheProbeForAnExtraByte() {
        val body = Body(-1)
        assertEquals("1234567890", response(body, Long.MAX_VALUE).convert<String>())
        assertTrue(body.closed)
    }
}
