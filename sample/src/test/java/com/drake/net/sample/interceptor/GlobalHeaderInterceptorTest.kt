package com.drake.net.sample.interceptor

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class GlobalHeaderInterceptorTest {
    @Test fun trustedOriginIsExactAndRequiresHttps() {
        val origin = "https://api.example.test".toHttpUrl()
        assertTrue("https://API.EXAMPLE.TEST:443/data".toHttpUrl().isTrustedOrigin(origin))
        for (url in listOf("http://api.example.test:443", "https://api.example.test:444",
            "https://sub.api.example.test", "https://api.example.test.other.test",
            "https://api.example.test@other.test", "https://other.test")) {
            assertFalse(url, url.toHttpUrl().isTrustedOrigin(origin))
        }
        val plaintext = "http://localhost".toHttpUrl()
        assertFalse(plaintext.isTrustedOrigin(plaintext))
    }

    @Test fun credentialsAreReadAtSendTimeAndNeverCopiedAcrossRedirects() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverKeys = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientKeys = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        MockWebServer().use { origin ->
            MockWebServer().use { foreign ->
                for (server in listOf(origin, foreign)) {
                    server.useHttps(serverKeys.sslSocketFactory(), false)
                    server.start()
                }
                var loggedIn = true
                var token = "first"
                val client = OkHttpClient.Builder()
                    .sslSocketFactory(clientKeys.sslSocketFactory(), clientKeys.trustManager)
                    .addNetworkInterceptor(GlobalHeaderInterceptor(origin.url("/"), { loggedIn }, { token }))
                    .build()
                fun send(url: HttpUrl) {
                    val request = Request.Builder().url(url).header("ToKeN", "stale").build()
                    client.newCall(request).execute().use { assertEquals(200, it.code) }
                }
                fun expect(server: MockWebServer, value: String?) {
                    val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                    assertEquals(listOfNotNull(value), request.headers.values("token"))
                }

                origin.enqueue(MockResponse().setResponseCode(302).setHeader("Location", foreign.url("/redirect")))
                foreign.enqueue(MockResponse().setBody("ok"))
                send(origin.url("/start"))
                expect(origin, "first")
                expect(foreign, null)

                foreign.enqueue(MockResponse().setBody("ok"))
                send(foreign.url("/direct"))
                expect(foreign, null)
                for ((login, value, expected) in listOf(
                    Triple(true, "updated", "updated"), Triple(false, "stale", null),
                    Triple(true, "  ", null), Triple(true, "invalid\nheader", null)
                )) {
                    loggedIn = login
                    token = value
                    origin.enqueue(MockResponse().setBody("ok"))
                    send(origin.url("/same"))
                    expect(origin, expected)
                }
            }
        }
    }

    @Test fun plaintextCannotReadOrSendCredentials() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse())
            val client = OkHttpClient.Builder().addNetworkInterceptor(
                GlobalHeaderInterceptor(server.url("/"), { error("login read") }, { error("token read") })
            ).build()
            val request = Request.Builder().url(server.url("/")).header("token", "stale").build()
            client.newCall(request).execute().close()
            assertNull(requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).getHeader("token"))
        }
    }
}
