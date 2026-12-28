package com.drake.net.result

import com.drake.net.Net
import com.drake.net.exception.NetErrorKind
import com.drake.net.netGet
import com.drake.net.netResult
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class NetFailureTransportTest {
    private val server = MockWebServer()
    private val impatient = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()

    @get:Rule
    val temporary = TemporaryFolder()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = server.url("/body").toString()

    private fun NetResult<*>.failure() = (this as NetResult.Failure).error

    private fun stalledBody() = MockResponse().setBody("late").setBodyDelay(2, TimeUnit.SECONDS)

    @Test
    fun bodyReadTimeoutIsRetryableWhileConverting() = runBlocking {
        server.enqueue(stalledBody())
        val failure = netResult { netGet<String>(url()) { okHttpClient = impatient } }.failure()
        assertEquals(NetErrorKind.PARSE, failure.kind)
        assertTrue(failure.cause.toString(), failure.isRetryable)
    }

    @Test
    fun bodyReadTimeoutIsRetryableWhileDownloading() = runBlocking {
        server.enqueue(stalledBody())
        val directory = temporary.newFolder()
        val failure = netResult {
            netGet<File>(url()) {
                okHttpClient = impatient
                setDownloadDir(directory)
            }
        }.failure()
        assertEquals(NetErrorKind.DOWNLOAD, failure.kind)
        assertTrue(failure.cause.toString(), failure.isRetryable)
    }

    @Test
    fun disconnectDuringTheBodyIsNotReportedAsRetryable() = runBlocking {
        val truncated = MockResponse().setBody("x".repeat(64 * 1024))
        server.enqueue(truncated.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val failure = netResult { netGet<String>(url()) }.failure()
        assertFalse(failure.cause.toString(), failure.isRetryable)
    }

    @Test
    fun canceledSynchronousCallsStayFailuresAfterConversion() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        var converted: NetResult<String>? = null
        val caller = thread {
            converted = Net.get(url()) { setId("sync-call") }.toResult<String>().toNetResult()
        }
        requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertTrue(Net.cancelId("sync-call"))
        caller.join(5_000)
        assertTrue(converted.toString(), converted is NetResult.Failure)
    }
}
