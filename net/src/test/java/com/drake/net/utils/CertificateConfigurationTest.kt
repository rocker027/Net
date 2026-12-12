package com.drake.net.utils

import com.drake.net.okhttp.setSSLCertificate
import com.drake.net.okhttp.trustSSLCertificate
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress
import javax.net.ssl.SSLException
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class CertificateConfigurationTest {

    @Test
    fun configuredCertificateCreatesTrustManagerThatRejectsOtherIssuers() {
        val input = TrackingInputStream(fixtureBytes("fixture-ca.pem"))
        val client = OkHttpClient.Builder().setSSLCertificate(input).build()
        val trustManager = requireNotNull(client.x509TrustManager)
        val configured = certificate("fixture-ca.pem")

        assertTrue(input.closed)
        // 這裡刻意以舊版入口作對照，避免重用該全域實例。
        @Suppress("DEPRECATION")
        assertNotSame(Https.UnSafeTrustManager, trustManager)
        trustManager.checkServerTrusted(arrayOf(configured), "RSA")
        assertTrue(trustManager.acceptedIssuers.any { it == configured })
        assertThrows(Exception::class.java) {
            trustManager.checkServerTrusted(arrayOf(certificate("other-ca.pem")), "RSA")
        }
    }

    @Test
    fun malformedCertificateFailsAndClosesEveryProvidedStream() {
        val invalid = TrackingInputStream("not a certificate".toByteArray())
        val unread = TrackingInputStream(fixtureBytes("fixture-ca.pem"))

        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(invalid, unread)
        }

        assertTrue(invalid.closed)
        assertTrue(unread.closed)
    }

    @Test
    fun emptyCertificateFailsAndClosesInput() {
        val input = TrackingInputStream(byteArrayOf())

        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(input)
        }

        assertTrue(input.closed)
    }

    @Test
    fun missingCertificatesDoNotSelectTrustAll() {
        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(*emptyArray<InputStream>())
        }
    }

    @Test
    fun certificateReadFailurePropagatesAndClosesInput() {
        val input = object : InputStream() {
            var closed = false
            override fun read(): Int = throw IOException("fixture read failure")
            override fun close() { closed = true }
        }

        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(input)
        }

        assertTrue(input.closed)
    }

    @Test
    fun legacyEntryAndNullManagerUsePlatformChecks() {
        val baseline = OkHttpClient()
        val clients = listOf(
            @Suppress("DEPRECATION") OkHttpClient.Builder().trustSSLCertificate().build(),
            OkHttpClient.Builder().setSSLCertificate(trustManager = null).build()
        )
        for (client in clients) {
            assertEquals(baseline.hostnameVerifier, client.hostnameVerifier)
            val trust = requireNotNull(client.x509TrustManager)
            assertTrue(trust.acceptedIssuers.isNotEmpty())
            assertThrows(Exception::class.java) {
                trust.checkServerTrusted(arrayOf(certificate("other-ca.pem")), "RSA")
            }
        }
    }

    @Test
    fun missingOrInvalidClientKeyMaterialCannotSilentlyDisableMutualTls() {
        for (password in listOf(null, "", "synthetic")) {
            val input = TrackingInputStream("invalid".toByteArray())
            assertThrows(Exception::class.java) {
                OkHttpClient.Builder().setSSLCertificate(null, input, password)
            }
            assertTrue(input.closed)
        }
        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(null, null, "synthetic")
        }
    }

    @Test
    fun invalidCaAlsoClosesClientKeyStream() {
        val bks = TrackingInputStream(byteArrayOf())
        assertThrows(Exception::class.java) {
            OkHttpClient.Builder().setSSLCertificate(
                byteArrayOf().inputStream(), bksFile = bks, password = "synthetic"
            )
        }
        assertTrue(bks.closed)
    }

    @Test
    fun customTrustStillRequiresTheCorrectHostnameAndPlatformRejectsAnUnknownCa() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val keys = HandshakeCertificates.Builder().heldCertificate(cert).build()
        MockWebServer().use { server ->
            server.useHttps(keys.sslSocketFactory(), false)
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(MockResponse().setBody("trusted"))
            server.enqueue(MockResponse().setBody("unexpected"))
            val client = OkHttpClient.Builder().setSSLCertificate(cert.certificatePem().byteInputStream()).build()
            val correct = Request.Builder().url(server.url("/").newBuilder().host("localhost").build()).build()
            val mismatch = correct.newBuilder().url(correct.url.newBuilder().host("127.0.0.1").build()).build()
            client.newCall(correct).execute().use { assertEquals("trusted", it.body?.string()) }
            assertThrows(SSLException::class.java) { client.newCall(mismatch).execute().close() }
            val defaults = OkHttpClient.Builder().setSSLCertificate(trustManager = null).build()
            assertThrows(SSLException::class.java) { defaults.newCall(correct).execute().close() }
        }
    }

    private fun fixtureBytes(name: String): ByteArray = requireNotNull(
        javaClass.getResourceAsStream("/com/drake/net/utils/$name")
    ).use { it.readBytes() }

    private fun certificate(name: String): X509Certificate =
        fixtureBytes(name).inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }

    private class TrackingInputStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
        override fun close() {
            closed = true
            super.close()
        }
    }
}
