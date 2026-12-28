package com.drake.net.okhttp

import com.drake.net.NetConfig
import com.drake.net.exception.NetErrorKind
import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.netGet
import com.drake.net.netResult
import com.drake.net.result.NetResult
import com.drake.net.result.findCause
import com.drake.net.result.isRetryable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OriginHeaderTest {
    private val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val serverKeys = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    private val clientKeys = HandshakeCertificates.Builder()
        .addTrustedCertificate(certificate.certificate).build()
    private val trusted = MockWebServer()
    private val foreign = MockWebServer()
    private val plaintext = MockWebServer()
    private val reads = AtomicInteger()

    @get:Rule
    val temporary = TemporaryFolder()

    @Before
    fun setUp() {
        for (server in listOf(trusted, foreign)) {
            server.useHttps(serverKeys.sslSocketFactory(), false)
            server.start()
        }
        plaintext.start()
    }

    @After
    fun tearDown() {
        listOf(trusted, foreign, plaintext).forEach { it.shutdown() }
    }

    private fun builder() = OkHttpClient.Builder()
        .sslSocketFactory(clientKeys.sslSocketFactory(), clientKeys.trustManager)

    private fun client(value: (Request) -> String? = { "secret" }) = builder()
        .addOriginHeader("token", trusted.url("/")) { reads.incrementAndGet(); value(it) }
        .build()

    private fun OkHttpClient.send(url: HttpUrl, edit: Request.Builder.() -> Unit = {}): Response {
        val request = Request.Builder().url(url).apply(edit).build()
        return newCall(request).execute().also { it.close() }
    }

    private fun MockWebServer.ok() = apply { enqueue(MockResponse().setBody("ok")) }

    private fun MockWebServer.redirect(code: Int, target: HttpUrl) =
        enqueue(MockResponse().setResponseCode(code).setHeader("Location", target))

    private fun MockWebServer.expectToken(vararg values: String) {
        val received = requireNotNull(takeRequest(2, TimeUnit.SECONDS))
        assertEquals(values.toList(), received.headers.values("token"))
    }

    private fun presetTokens(): Request.Builder.() -> Unit = {
        addHeader("ToKeN", "stale-1")
        addHeader("TOKEN", "stale-2")
    }

    @Test
    fun trustedOriginRequiresHttpsAndTheExactHostAndPort() {
        val origin = "https://api.example.test".toHttpUrl()
        assertTrue("https://API.EXAMPLE.TEST:443/data?q=1".toHttpUrl().isTrustedOrigin(origin))
        val rejected = listOf(
            "http://api.example.test:443", "https://api.example.test:444", "https://sub.api.example.test",
            "https://example.test", "https://api.example.test.other.test", "https://api.example.test.",
            "https://api.example.test@other.test", "https://other.test/api.example.test"
        )
        for (url in rejected) assertFalse(url, url.toHttpUrl().isTrustedOrigin(origin))
        val insecure = "http://localhost".toHttpUrl()
        assertFalse(insecure.isTrustedOrigin(insecure))
        assertFalse("https://localhost".toHttpUrl().isTrustedOrigin(insecure))
        assertFalse(origin.isTrustedOrigin("http://api.example.test:443".toHttpUrl()))
    }

    @Test
    fun trustedDestinationReceivesTheProviderValueInPlaceOfCallerValues() {
        trusted.ok()
        client().send(trusted.url("/data"), presetTokens())
        trusted.expectToken("secret")
    }

    @Test
    fun untrustedDestinationLosesCallerValuesWithoutReadingTheProvider() {
        foreign.ok()
        client().send(foreign.url("/data"), presetTokens())
        foreign.expectToken()
        assertEquals(0, reads.get())
    }

    @Test
    fun plaintextOnTheSameHostAndPortGetsNothing() {
        plaintext.ok()
        val secureTwin = plaintext.url("/").newBuilder().scheme("https").build()
        val client = builder().addOriginHeader("token", secureTwin) { reads.incrementAndGet(); "secret" }.build()
        client.send(plaintext.url("/data"), presetTokens())
        plaintext.expectToken()
        assertEquals(0, reads.get())
    }

    @Test
    fun redirectsAwayFromTheOriginDropTheHeader() {
        for (code in listOf(302, 307, 308)) {
            trusted.redirect(code, foreign.url("/target"))
            foreign.ok()
            client().send(trusted.url("/start")) { if (code != 302) post("payload".toRequestBody()) }
            trusted.expectToken("secret")
            foreign.expectToken()
        }
    }

    @Test
    fun downgradeToPlaintextDropsTheHeader() {
        trusted.redirect(302, plaintext.url("/target"))
        plaintext.ok()
        client().send(trusted.url("/start"))
        trusted.expectToken("secret")
        plaintext.expectToken()
    }

    @Test
    fun redirectsIntoTheOriginGetNothing() {
        for (code in listOf(302, 307, 308)) {
            foreign.redirect(code, trusted.url("/target"))
            trusted.ok()
            client().send(foreign.url("/start")) { if (code != 302) post("payload".toRequestBody()) }
            foreign.expectToken()
            trusted.expectToken()
        }
        plaintext.redirect(302, trusted.url("/target"))
        trusted.ok()
        client().send(plaintext.url("/start"))
        plaintext.expectToken()
        trusted.expectToken()
        assertEquals(0, reads.get())
    }

    @Test
    fun plaintextHopsRewrittenToHttpsStillGetNothing() {
        val secureTwin = plaintext.url("/").newBuilder().scheme("https").build()
        val rewrite = Interceptor { chain ->
            val request = chain.request()
            val secureUrl = request.url.newBuilder().scheme("https").build()
            chain.proceed(if (request.isHttps) request else request.newBuilder().url(secureUrl).build())
        }
        val client = builder()
            .addNetworkInterceptor(rewrite)
            .addOriginHeader("token", trusted.url("/"), secureTwin) { reads.incrementAndGet(); "secret" }
            .build()
        trusted.redirect(302, plaintext.url("/target"))
        plaintext.ok()
        client.send(trusted.url("/start"))
        trusted.expectToken("secret")
        plaintext.expectToken()
        assertEquals(1, reads.get())
    }

    @Test
    fun valuesAddedByApplicationInterceptorsAreRemovedForOtherOrigins() {
        foreign.ok()
        val client = builder()
            .addInterceptor(Interceptor { it.proceed(it.request().newBuilder().header("token", "global").build()) })
            .addOriginHeader("token", trusted.url("/")) { "secret" }
            .build()
        client.send(foreign.url("/data"))
        foreign.expectToken()
    }

    private fun Throwable.describeChain() = generateSequence(this) { it.cause }.joinToString { it.toString() }

    @Test
    fun invalidValuesStopTheRequestWithoutEchoingThem() {
        val secrets = listOf("leak\r\nInjected: 1", "leak\u0000", "leak\u007f", "leak-é")
        for (secret in secrets) {
            val attempts = AtomicInteger()
            val client = client { attempts.incrementAndGet(); secret }
            val failure = assertThrows(ProtocolException::class.java) { client.send(trusted.url("/data")) }
            assertFalse(failure.describeChain(), failure.describeChain().contains("leak"))
            assertEquals(1, attempts.get())
        }
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun invalidValuesAreNotRetryableThroughNet() = runBlocking {
        val shared = client { "leak\n" }
        val outcome = netResult { netGet<String>(trusted.url("/data").toString()) { okHttpClient = shared } }
        val failure = (outcome as NetResult.Failure).error
        assertNotNull(failure.findCause<ProtocolException>())
        assertFalse(failure.isRetryable)
        assertFalse(failure.cause.describeChain(), failure.cause.describeChain().contains("leak"))
        assertEquals(0, trusted.requestCount)
    }

    private fun OkHttpClient.failureOf(url: HttpUrl): IOException? {
        val call = newCall(Request.Builder().url(url).build())
        val finished = CountDownLatch(1)
        var reported: IOException? = null
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                reported = e
                finished.countDown()
            }

            override fun onResponse(call: Call, response: Response) {
                response.close()
                finished.countDown()
            }
        })
        try {
            assertTrue("call did not finish", finished.await(5, TimeUnit.SECONDS))
        } finally {
            call.cancel()
        }
        return reported
    }

    private fun providerExceptions() = listOf(
        IllegalStateException("storage locked"), IOException("disk"), CancellationException("stop")
    )

    @Test
    fun providerExceptionsStopTheRequestAsProtocolErrors() {
        for (bug in providerExceptions()) {
            val wrapped = assertThrows(ProtocolException::class.java) {
                client { throw bug }.send(trusted.url("/data"))
            }
            assertSame(bug, wrapped.cause)
            assertEquals("origin header 'token' provider failed", wrapped.message)
        }
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun providerErrorsPropagateUnchanged() {
        val fatal = AssertionError("fatal")
        val actual = assertThrows(Throwable::class.java) { client { throw fatal }.send(trusted.url("/data")) }
        assertSame(fatal, actual)
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun interruptedProvidersKeepTheInterruptStatus() {
        assertThrows(ProtocolException::class.java) {
            client { throw InterruptedException() }.send(trusted.url("/data"))
        }
        assertTrue(Thread.interrupted())
    }

    @Test
    fun asynchronousCallsReportProviderFailuresThroughTheCallback() {
        for (bug in providerExceptions()) {
            val reported = client { throw bug }.failureOf(trusted.url("/data"))
            assertTrue(reported.toString(), reported is ProtocolException)
            assertSame(bug, reported?.cause)
        }
    }

    @Test
    fun providerFailuresAfterARefusedStreamEndTheCall() {
        val refused = MockResponse().setSocketPolicy(SocketPolicy.RESET_STREAM_AT_START)
        trusted.enqueue(refused.setHttp2ErrorCode(7))
        val client = client { if (reads.get() > 1) throw IOException("refresh failed") else "secret" }
        val reported = client.failureOf(trusted.url("/data"))
        assertTrue(reported.toString(), reported is ProtocolException)
        assertEquals(2, reads.get())
    }

    @Test
    fun providerCancellationStaysCancellationThroughNet() {
        val shared = client { throw CancellationException("stop") }
        assertThrows(CancellationException::class.java) {
            runBlocking { netResult { netGet<String>(trusted.url("/data").toString()) { okHttpClient = shared } } }
        }
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun providerCancellationFromADirectCallSurfacesAsAFailureCausedByCancellation() {
        val shared = client { throw CancellationException("stop") }
        val failure = assertThrows(Throwable::class.java) {
            runBlocking { netGet<String>(trusted.url("/data").toString()) { okHttpClient = shared } }
        }
        assertFalse(failure.describeChain(), failure is CancellationException)
        val chain = generateSequence(failure) { it.cause }
        assertTrue(failure.describeChain(), chain.any { it is CancellationException })
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun providerNetworkFailuresAreNotClassifiedAsTimeoutsThroughNet() = runBlocking {
        val shared = client { throw SocketTimeoutException("login server") }
        val outcome = netResult { netGet<String>(trusted.url("/data").toString()) { okHttpClient = shared } }
        val failure = (outcome as NetResult.Failure).error
        assertEquals(NetErrorKind.NETWORK, failure.kind)
        assertFalse(failure.isRetryable)
        assertNotNull(failure.findCause<SocketTimeoutException>())
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun controlOnlyValuesAreRejectedRatherThanTreatedAsAbsent() {
        for (value in listOf("\n", "\r\n", "\u00a0", "\u001c")) {
            trusted.ok()
            assertThrows(ProtocolException::class.java) { client { value }.send(trusted.url("/data")) }
        }
        assertEquals(0, trusted.requestCount)
    }

    @Test
    fun absentValuesRemoveTheHeader() {
        for (value in listOf(null, "", "   ", "\t ")) {
            trusted.ok()
            client { value }.send(trusted.url("/data"), presetTokens())
            trusted.expectToken()
        }
    }

    @Test
    fun visibleAsciiSpacesAndTabsAreAccepted() {
        trusted.ok()
        client { "Bearer a.b-c_d~\t!" }.send(trusted.url("/data"))
        trusted.expectToken("Bearer a.b-c_d~\t!")
    }

    @Test
    fun registrationRejectsUnsafeConfiguration() {
        val origin = "https://api.example.test".toHttpUrl()
        val rejected = listOf<() -> Unit>(
            { builder().addOriginHeader("token", "http://api.example.test".toHttpUrl()) { "v" } },
            { builder().addOriginHeader("token", origin, "http://other.test".toHttpUrl()) { "v" } },
            { builder().addOriginHeader("token") { "v" } },
            { builder().addOriginHeader("", origin) { "v" } },
            { builder().addOriginHeader("bad name", origin) { "v" } },
            { builder().addOriginHeader("Host", origin) { "v" } },
            { builder().addOriginHeader("content-length", origin) { "v" } },
            { builder().addOriginHeader("Transfer-Encoding", origin) { "v" } },
            { builder().addOriginHeader("connection", origin) { "v" } },
            { builder().addOriginHeader("token:", origin) { "v" } },
            { builder().addOriginHeader(":authority", origin) { "v" } },
            { builder().addOriginHeader("token", origin) { "v" }.addOriginHeader("TOKEN", origin) { "v" } },
            { client().newBuilder().addOriginHeader("Token", origin) { "v" } }
        )
        rejected.forEachIndexed { index, register ->
            assertThrows("case $index", IllegalArgumentException::class.java) { register() }
        }
    }

    @Test
    fun everyAttemptReadsTheLatestValue() {
        val client = builder()
            .addInterceptor(RetryInterceptor(2))
            .addOriginHeader("token", trusted.url("/")) { "value-${reads.incrementAndGet()}" }
            .build()
        trusted.enqueue(MockResponse().setResponseCode(503))
        trusted.redirect(302, trusted.url("/target"))
        trusted.ok()
        client.send(trusted.url("/data"))
        trusted.expectToken("value-1")
        trusted.expectToken("value-2")
        trusted.expectToken("value-3")
    }

    @Test
    fun severalOriginsShareOneRegistrationAndOthersAreExcluded() {
        val second = MockWebServer()
        second.useHttps(serverKeys.sslSocketFactory(), false)
        second.start()
        second.use {
            val client = builder()
                .addOriginHeader("token", trusted.url("/"), second.url("/")) { "port-${it.url.port}" }
                .build()
            for (server in listOf(trusted, second, foreign)) {
                server.ok()
                client.send(server.url("/data"))
            }
            trusted.expectToken("port-${trusted.port}")
            second.expectToken("port-${second.port}")
            foreign.expectToken()
        }
    }

    @Test
    fun differentHeaderNamesDoNotInterfere() {
        val client = builder()
            .addOriginHeader("token", trusted.url("/")) { "a" }
            .addOriginHeader("x-key", foreign.url("/")) { "b" }
            .build()
        trusted.ok()
        foreign.ok()
        client.send(trusted.url("/data"))
        client.send(foreign.url("/data"))
        val first = requireNotNull(trusted.takeRequest(2, TimeUnit.SECONDS))
        val second = requireNotNull(foreign.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("a" to null, first.getHeader("token") to first.getHeader("x-key"))
        assertEquals(null to "b", second.getHeader("token") to second.getHeader("x-key"))
    }

    @Test
    fun netRequestsKeepTheSameGuarantees() = runBlocking {
        val shared = client()
        trusted.redirect(302, foreign.url("/target"))
        foreign.ok()
        netGet<String>(trusted.url("/start").toString()) { okHttpClient = shared }
        trusted.expectToken("secret")
        foreign.expectToken()

        trusted.ok()
        netGet<String>(trusted.url("/override").toString()) {
            okHttpClient = builder().build()
            setClient { addOriginHeader("token", trusted.url("/")) { "per-request" } }
        }
        trusted.expectToken("per-request")
    }

    private fun Response.exposedTokens(): List<String> = generateSequence(this) { it.priorResponse }
        .flatMap { listOfNotNull(it.request, it.networkResponse?.request).asSequence() }
        .flatMap { it.headers("token").asSequence() }
        .toList()

    @Test
    fun attachedValuesNeverFlowBackToTheApplicationLayer() {
        trusted.redirect(302, foreign.url("/target"))
        foreign.ok()
        var observed = emptyList<String>()
        val client = builder()
            .addInterceptor(Interceptor { chain ->
                chain.proceed(chain.request()).also { observed = it.exposedTokens() }
            })
            .addOriginHeader("token", trusted.url("/")) { "secret" }
            .build()
        val response = client.send(trusted.url("/start"))
        assertEquals(listOf("redacted"), observed)
        assertEquals(listOf("redacted"), response.exposedTokens())
        assertNull(response.request.header("token"))
        trusted.expectToken("secret")
        foreign.expectToken()
    }

    @Test
    fun stackedRegistrationsBothHideTheirValues() {
        trusted.ok()
        val client = builder()
            .addOriginHeader("token", trusted.url("/")) { "secret" }
            .addOriginHeader("x-key", trusted.url("/")) { "key-secret" }
            .build()
        val sent = requireNotNull(client.send(trusted.url("/data")).networkResponse).request
        assertEquals("redacted" to "redacted", sent.header("token") to sent.header("x-key"))
        val received = requireNotNull(trusted.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("secret" to "key-secret", received.getHeader("token") to received.getHeader("x-key"))
    }

    private fun OkHttpClient.read(url: HttpUrl): String =
        newCall(Request.Builder().url(url).build()).execute().use { requireNotNull(it.body).string() }

    private fun varied(body: String) = MockResponse()
        .setHeader("Cache-Control", "max-age=600")
        .setHeader("Vary", "token")
        .setBody(body)

    @Test
    fun variedResponsesNeverPersistTheValue() {
        val directory = temporary.newFolder()
        var current = "secret-one"
        Cache(directory, 1_000_000L).use { cache ->
            val client = builder().cache(cache).addOriginHeader("token", trusted.url("/")) { current }.build()
            repeat(2) { trusted.enqueue(varied("body-$it")) }
            assertEquals("body-0", client.read(trusted.url("/data")))
            cache.flush()
            val stored = directory.walk().filter { it.isFile }.joinToString { it.readText(Charsets.ISO_8859_1) }
            assertTrue(stored, stored.contains("redacted"))
            assertFalse(stored, stored.contains("secret-one"))
            current = "secret-two"
            assertEquals("body-1", client.read(trusted.url("/data")))
            assertEquals(2, trusted.requestCount)
        }
    }

    @Test
    fun anonymousVariedResponsesAreNotReusedAfterSigningIn() {
        var current: String? = null
        Cache(temporary.newFolder(), 1_000_000L).use { cache ->
            val client = builder().cache(cache).addOriginHeader("token", trusted.url("/")) { current }.build()
            trusted.enqueue(varied("anonymous"))
            trusted.enqueue(varied("signed-in"))
            assertEquals("anonymous", client.read(trusted.url("/data")))
            current = "secret"
            assertEquals("signed-in", client.read(trusted.url("/data")))
        }
    }

    @Test
    fun variedResponsesReachedThroughAForeignRedirectAreNotReused() {
        Cache(temporary.newFolder(), 1_000_000L).use { cache ->
            val client = builder().cache(cache).addOriginHeader("token", trusted.url("/")) { "secret" }.build()
            foreign.redirect(302, trusted.url("/data"))
            trusted.enqueue(varied("anonymous"))
            trusted.enqueue(varied("signed-in"))
            assertEquals("anonymous", client.read(foreign.url("/start")))
            assertEquals("signed-in", client.read(trusted.url("/data")))
        }
    }

    @Test
    fun responseObjectsDistinguishSentFromUnsentValues() {
        var current: String? = null
        val client = client { current }
        trusted.ok()
        trusted.ok()
        val unsent = client.send(trusted.url("/data"))
        current = "secret"
        val sent = client.send(trusted.url("/data"))
        assertEquals("not-sent", unsent.networkResponse?.request?.header("token"))
        assertEquals("redacted", sent.networkResponse?.request?.header("token"))
    }

    @Test
    fun theGlobalNetClientKeepsTheSameGuarantees() {
        val previous = NetConfig.okHttpClient
        try {
            NetConfig.initialize(trusted.url("/").toString().removeSuffix("/")) {
                sslSocketFactory(clientKeys.sslSocketFactory(), clientKeys.trustManager)
                addOriginHeader("token", trusted.url("/")) { "global" }
            }
            trusted.redirect(302, foreign.url("/target"))
            foreign.ok()
            runBlocking { netGet<String>("/start") }
            trusted.expectToken("global")
            foreign.expectToken()
        } finally {
            NetConfig.host = ""
            NetConfig.okHttpClient = previous
        }
    }

    @Test
    fun webSocketUpgradesAreOutsideThisProtection() {
        foreign.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {}))
        val request = Request.Builder().url(foreign.url("/socket")).header("token", "caller").build()
        val socket: WebSocket = client().newWebSocket(request, object : WebSocketListener() {})
        val upgrade = foreign.takeRequest(2, TimeUnit.SECONDS)
        socket.cancel()
        assertNotNull(upgrade)
        assertEquals("caller", requireNotNull(upgrade).getHeader("token"))
        assertEquals(0, reads.get())
    }
}
