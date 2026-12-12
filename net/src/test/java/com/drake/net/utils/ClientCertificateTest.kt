package com.drake.net.utils

import com.drake.net.okhttp.setSSLCertificate
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ClientCertificateTest {
    @Test fun clientStoreRequiresAnActualKeyAndUsesItDuringMutualTls() {
        val password = UUID.randomUUID().toString()
        val serverIdentity = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val clientIdentity = HeldCertificate.Builder().commonName("Local test client").build()
        val keys = KeyStore.getInstance("BKS").apply { load(null, null) }
        fun encodedStore() = ByteArrayOutputStream().apply { keys.store(this, password.toCharArray()) }.toByteArray()
        fun client() = OkHttpClient.Builder().setSSLCertificate(
            serverIdentity.certificatePem().byteInputStream(),
            bksFile = encodedStore().inputStream(), password = password
        ).build()

        assertThrows(IllegalArgumentException::class.java) { client() }
        keys.setKeyEntry("client", clientIdentity.keyPair.private, password.toCharArray(), arrayOf(clientIdentity.certificate))
        val serverKeys = HandshakeCertificates.Builder().heldCertificate(serverIdentity)
            .addTrustedCertificate(clientIdentity.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverKeys.sslSocketFactory(), false)
            server.requireClientAuth()
            server.enqueue(MockResponse().setBody("authenticated"))
            val request = Request.Builder().url(server.url("/")).build()
            client().newCall(request).execute().use {
                assertEquals("authenticated", it.body?.string())
                assertEquals(clientIdentity.certificate, it.handshake?.localCertificates?.single())
            }
        }
    }
}
