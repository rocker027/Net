package com.drake.net.okhttp

import android.util.Log
import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.R
import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.emitNet
import com.drake.net.exception.NetErrorKind
import com.drake.net.interfaces.NetErrorHandler
import com.drake.net.interfaces.SilentNetErrorHandler
import com.drake.net.netFlow
import com.drake.net.netGet
import com.drake.net.netResult
import com.drake.net.result.NetResult
import com.drake.net.result.NetState
import com.drake.net.result.findCause
import com.drake.net.result.isRetryable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToast
import java.io.IOException
import java.net.ProtocolException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class OriginHeaderFailureTest {
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverKeys = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val clientKeys = HandshakeCertificates.Builder()
        .addTrustedCertificate(certificate.certificate).build()
    private val trusted = MockWebServer()
    private val entered = AtomicBoolean()
    private var previousDebug = false

    @Before
    fun setUp() {
        NetConfig.app = RuntimeEnvironment.getApplication()
        previousDebug = NetConfig.debug
        NetConfig.debug = true
        trusted.useHttps(serverKeys.sslSocketFactory(), false)
        trusted.start()
    }

    @After
    fun tearDown() {
        NetConfig.debug = previousDebug
        trusted.shutdown()
    }

    private fun client(callTimeoutMillis: Long = 0, value: () -> String?) = OkHttpClient.Builder()
        .sslSocketFactory(clientKeys.sslSocketFactory(), clientKeys.trustManager)
        .callTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        .addOriginHeader("token", trusted.url("/")) { value() }
        .build()

    private fun expired(limitMillis: Long = 20): String =
        runBlocking { withTimeout(limitMillis) { delay(5_000); "late" } }

    private fun stalled(outcome: () -> String?): () -> String? = {
        entered.set(true)
        Thread.sleep(1_500)
        outcome()
    }

    private fun url() = trusted.url("/data").toString()

    private suspend fun fetch(shared: OkHttpClient) = netGet<String>(url()) { okHttpClient = shared }

    private fun directFailure(shared: OkHttpClient): Throwable =
        assertThrows(Throwable::class.java) { runBlocking { fetch(shared) } }

    private fun synchronousFailure(shared: OkHttpClient): Throwable =
        assertThrows(Throwable::class.java) { Net.get(url()) { okHttpClient = shared }.execute<String>() }

    private fun Throwable.chain() = generateSequence(this) { it.cause }.toList()

    private fun assertNoCancellation(failure: Throwable) =
        assertTrue(failure.chain().toString(), failure.chain().none { it is CancellationException })

    private fun failureThroughNet(shared: OkHttpClient) = runBlocking {
        (netResult { fetch(shared) } as NetResult.Failure).error
    }

    @Test
    fun aProviderTimeoutIsAnOrdinaryFailureThroughNet() {
        val failure = failureThroughNet(client { expired() })
        assertEquals(NetErrorKind.NETWORK, failure.kind)
        assertFalse(failure.isRetryable)
        assertNoCancellation(failure.cause)
        val timedOut = requireNotNull(failure.findCause<ProtocolException>()?.cause)
        assertEquals("origin header 'token' provider timed out", timedOut.message)
        assertTrue(timedOut is IOException)
        assertTrue(timedOut.suppressed.single() is TimeoutCancellationException)
        assertNull(failure.findCause<TimeoutCancellationException>())
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun aProviderTimeoutLeavesTheCallingCoroutineRunning() = runBlocking {
        val shared = client { expired() }
        var reached = false
        launch { netResult { fetch(shared) }; reached = true }.join()
        assertTrue(reached)
    }

    @Test
    fun aProviderTimeoutEndsStateFlowsInFailure() = runBlocking {
        val shared = client { expired() }
        val state = MutableStateFlow<NetState<String>>(NetState.Idle)
        launch { state.emitNet { fetch(shared) } }.join()
        assertTrue(state.value.toString(), state.value is NetState.Failure)
        val emitted = netFlow { fetch(shared) }.toList()
        assertTrue(emitted.toString(), emitted.last() is NetState.Failure)
    }

    @Test
    fun aTimeoutTheProviderWrappedIsStillAProviderFailure() {
        val wrappers = listOf<(Throwable) -> Exception>(
            { IOException("refresh", it) },
            { IllegalStateException(it) },
            { IOException(IllegalStateException(it)) }
        )
        for (wrap in wrappers) {
            var thrown: Exception? = null
            val shared = client {
                try {
                    expired()
                } catch (e: TimeoutCancellationException) {
                    throw wrap(e).also { thrown = it }
                }
            }
            val failure = failureThroughNet(shared)
            assertNoCancellation(failure.cause)
            val replaced = requireNotNull(failure.findCause<ProtocolException>()?.cause)
            assertSame(thrown, replaced.suppressed.single())
        }
    }

    @Test
    fun aPlainCancellationTheProviderWrappedStaysCancellation() {
        val shared = client { throw IOException("refresh", CancellationException("signed out")) }
        assertThrows(CancellationException::class.java) { runBlocking { netResult { fetch(shared) } } }
    }

    private fun asynchronousFailure(shared: OkHttpClient): IOException? {
        val finished = CountDownLatch(1)
        var reported: IOException? = null
        shared.newCall(Request.Builder().url(url()).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                reported = e
                finished.countDown()
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
                finished.countDown()
            }
        })
        assertTrue("call did not finish", finished.await(5, TimeUnit.SECONDS))
        return reported
    }

    @Test
    fun synchronousAndAsynchronousCallsSeeNoCancellationEither() {
        val shared = client { expired() }
        val enqueued = requireNotNull(asynchronousFailure(shared))
        assertTrue(enqueued.toString(), enqueued is ProtocolException)
        assertEquals("origin header 'token' provider failed", enqueued.message)
        assertNoCancellation(enqueued)
        assertNoCancellation(synchronousFailure(shared))
        assertNoCancellation(directFailure(shared))
    }

    @Test
    fun aCancelledCallerStillSeesCancellationWhenTheProviderTimesOut() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val shared = client {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            expired()
        }
        var reached = false
        val caller = launch(Dispatchers.Default) { netResult { fetch(shared) }; reached = true }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        caller.cancel()
        release.countDown()
        caller.join()
        assertTrue(caller.isCancelled)
        assertFalse(reached)
    }

    @Test
    fun callTimeoutExpiringInsideTheProviderIsARetryableTimeout() {
        val providers = listOf(
            stalled { "secret" },
            stalled { throw IOException("storage") },
            { entered.set(true); expired(1_500) }
        )
        for (provider in providers) {
            entered.set(false)
            val failure = failureThroughNet(client(1_000, provider))
            assertTrue(entered.get())
            assertEquals(failure.cause.chain().toString(), NetErrorKind.TIMEOUT, failure.kind)
            assertTrue(failure.isRetryable)
        }
    }

    @Test
    fun callTimeoutDoesNotTurnAProviderCancellationIntoAFailure() {
        val shared = client(1_000, stalled { throw CancellationException("stop") })
        assertThrows(CancellationException::class.java) { runBlocking { netResult { fetch(shared) } } }
        assertTrue(entered.get())
    }

    @Test
    fun synchronousCallsDoNotConvertAnExpiredCallTimeout() {
        val shared = client(1_000, stalled { throw IOException("storage") })
        NetErrorHandler.DEFAULT.onError(synchronousFailure(shared))
        assertTrue(entered.get())
        val expected = NetConfig.app.getString(R.string.net_other_error)
        assertEquals(expected, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aTimeoutTheProviderTurnedIntoCancellationStaysCancellation() {
        val shared = client {
            try {
                expired()
            } catch (e: TimeoutCancellationException) {
                throw CancellationException("gave up", e)
            }
        }
        assertThrows(CancellationException::class.java) { runBlocking { netResult { fetch(shared) } } }
    }

    @Test
    fun aCallerDeadlineStillCancelsWhileTheProviderTimesOut() {
        val shared = client(value = stalled { expired() })
        assertNull(runBlocking { withTimeoutOrNull(1_000) { netResult { fetch(shared) } } })
        assertTrue(entered.get())
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking { withTimeout(1_000) { fetch(shared) } }
        }
    }

    @Test
    fun diagnosticsReportAProviderTimeoutAsANetworkError() {
        val events = mutableListOf<NetEvent>()
        val shared = client { expired() }
        assertThrows(Throwable::class.java) {
            runBlocking {
                netGet<String>(url()) {
                    okHttpClient = shared
                    diagnostics = NetEventListener { events.add(it) }
                }
            }
        }
        assertEquals(NetErrorKind.NETWORK, events.filterIsInstance<NetEvent.Finished>().single().error)
    }

    private fun netLogs() = ShadowLog.getLogs().count { it.tag == NetConfig.TAG && it.type == Log.DEBUG }

    @Test
    fun theBuiltInHandlersStillReportProviderCancellationAndTimeoutFromDirectCalls() {
        val providers = listOf<() -> String?>({ throw CancellationException("stop") }, { expired() })
        for (provider in providers) {
            val failure = directFailure(client(value = provider))
            ShadowToast.reset()
            NetErrorHandler.DEFAULT.onError(failure)
            val expected = NetConfig.app.getString(R.string.request_failure)
            assertEquals(expected, ShadowToast.getTextOfLatestToast())
            val before = netLogs()
            SilentNetErrorHandler.onError(failure)
            assertEquals(before + 1, netLogs())
        }
    }
}
