package com.drake.net.result

import com.drake.net.exception.ConvertException
import com.drake.net.exception.DownloadFileException
import com.drake.net.exception.HttpFailureException
import com.drake.net.exception.HttpResponseException
import com.drake.net.exception.NetConnectException
import com.drake.net.exception.NetException
import com.drake.net.exception.NetSocketTimeoutException
import com.drake.net.exception.NetUnknownHostException
import com.drake.net.exception.NetworkingException
import com.drake.net.exception.RequestParamsException
import com.drake.net.exception.ResponseException
import com.drake.net.exception.ServerResponseException
import com.drake.net.exception.URLParseException
import kotlinx.coroutines.CancellationException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class NetFailureReadersTest {
    private class TokenExpired(request: Request) : NetException(request)
    private class LoginRequired(response: Response) : HttpResponseException(response)

    private val request = Request.Builder().url("https://example.com/").build()

    private fun response(code: Int, retryAfter: String? = null): Response {
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("m")
        if (retryAfter != null) builder.header("Retry-After", retryAfter)
        return builder.build()
    }

    @Test
    fun findCauseSearchesTheWholeChain() {
        val target = ResponseException(response(200), tag = "42")
        val failure = NetFailure(IllegalStateException(RuntimeException(target)))
        assertSame(target, failure.findCause<ResponseException>())
        assertSame(target, failure.findCause(ResponseException::class.java))
        assertNull(failure.findCause<SSLException>())
    }

    @Test(timeout = 2_000)
    fun findCauseTerminatesOnCyclicCauses() {
        val first = IllegalStateException("first")
        val second = IllegalArgumentException("second")
        first.initCause(second)
        second.initCause(first)
        assertNull(NetFailure(first).findCause<IOException>())
    }

    @Test
    fun businessTagComesFromTheResponseException() {
        val wrapped = IllegalStateException(ResponseException(response(200), tag = "1001"))
        assertEquals("1001", NetFailure(wrapped).businessTag)
        assertNull(NetFailure(IOException()).businessTag)
    }

    @Test
    fun retryableFailures() {
        val causes = listOf(
            NetSocketTimeoutException(request),
            SocketTimeoutException(),
            NetConnectException(request, cause = ConnectException()),
            NetUnknownHostException(request),
            NetworkingException(request),
            HttpFailureException(request, cause = IOException("unexpected end of stream")),
            HttpFailureException(request, cause = SSLException("connection reset")),
            HttpFailureException(request, cause = SSLHandshakeException("closed during handshake")),
            IOException("reset"),
            RequestParamsException(response(408)),
            ServerResponseException(response(502)),
            ServerResponseException(response(503)),
            ConvertException(response(504)),
            HttpFailureException(request, cause = InterruptedIOException("timeout")),
            ConvertException(response(200), cause = SocketTimeoutException()),
            DownloadFileException(response(200), cause = SocketTimeoutException())
        )
        for (cause in causes) assertEquals(cause.toString(), true, NetFailure(cause).isRetryable)
    }

    @Test
    fun permanentFailuresAreNotRetryable() {
        val untrusted = SSLHandshakeException("untrusted").apply { initCause(CertificateException()) }
        val causes = listOf(
            HttpFailureException(request, cause = untrusted),
            HttpFailureException(request, cause = SSLPeerUnverifiedException("host mismatch")),
            HttpFailureException(request, cause = ProtocolException("too many follow-up requests")),
            HttpFailureException(request, cause = UnknownServiceException("cleartext not permitted")),
            HttpFailureException(request, cause = IllegalStateException("interceptor bug")),
            RequestParamsException(response(404)),
            ServerResponseException(response(500)),
            ServerResponseException(response(501)),
            ConvertException(response(200), cause = IOException("body")),
            ResponseException(response(200)),
            DownloadFileException(response(200), cause = IOException("disk full")),
            URLParseException("bad url"),
            CancellationException("cancelled"),
            IllegalStateException("bug"),
            HttpFailureException(request, cause = FileNotFoundException("gone")),
            HttpFailureException(request),
            NetConnectException(request, cause = SSLPeerUnverifiedException("pinned")),
            TokenExpired(request),
            LoginRequired(response(200)),
            ResponseException(response(503)),
            RequestParamsException(response(429))
        )
        for (cause in causes) assertEquals(cause.toString(), false, NetFailure(cause).isRetryable)
    }

    @Test
    fun retryAfterIsReportedEvenWhenTheStatusIsNotRetryable() {
        val limited = NetFailure(RequestParamsException(response(429, "120")))
        assertEquals(false, limited.isRetryable)
        assertEquals(120_000L, limited.retryAfterMillis)
    }

    @Test
    fun retryAfterAcceptsDelaySeconds() {
        val cases = mapOf("120" to 120_000L, "0" to 0L, "-1" to null, "1.5" to null, "soon" to null,
            "9223372036854775807" to null, "99999999999999999999" to null)
        for ((header, expected) in cases) {
            assertEquals(header, expected, NetFailure(ConvertException(response(503, header))).retryAfterMillis)
        }
    }

    @Test
    fun retryAfterAcceptsHttpDates() {
        val dated = response(503, "Wed, 21 Oct 2026 07:28:00 GMT")
        val target = requireNotNull(dated.headers.getDate("Retry-After")).time
        assertEquals(30_000L, dated.retryAfterMillis(target - 30_000))
        assertEquals(0L, dated.retryAfterMillis(target + 30_000))
    }

    @Test
    fun retryAfterIsAbsentWithoutHeaderOrResponse() {
        assertNull(NetFailure(ConvertException(response(503))).retryAfterMillis)
        assertNull(NetFailure(IOException()).retryAfterMillis)
    }
}
