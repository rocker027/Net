package com.drake.net.request

import com.drake.net.Net
import com.drake.net.component.Progress
import com.drake.net.interfaces.ProgressListener
import com.drake.net.netGet
import com.drake.net.netPost
import kotlinx.coroutines.runBlocking
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ProgressLambdaTest {
    private val server = MockWebServer()
    private val size = 64 * 1024L

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun downloadLambdaReceivesTheFinishedProgress() = runBlocking {
        server.enqueue(MockResponse().setBody("a".repeat(size.toInt())))
        val received = CopyOnWriteArrayList<Progress>()
        netGet<String>(server.url("/file").toString()) { onDownloadProgress { received += it } }
        assertTrue(received.last().finish)
        assertEquals(size, received.last().currentByteCount)
    }

    @Test
    fun uploadLambdaReceivesTheFinishedProgress() = runBlocking {
        server.enqueue(MockResponse().setBody("ok"))
        val received = CopyOnWriteArrayList<Progress>()
        netPost<String>(server.url("/upload").toString()) {
            body = ByteArray(size.toInt()).toRequestBody()
            onUploadProgress { received += it }
        }
        assertTrue(received.last().finish)
        assertEquals(size, received.last().currentByteCount)
    }

    @Test
    fun eachCallRegistersItsOwnRemovableListener() {
        val received = CopyOnWriteArrayList<String>()
        lateinit var first: ProgressListener
        lateinit var second: ProgressListener
        lateinit var uploaded: ProgressListener
        val request = Net.post(server.url("/listeners").toString()) {
            first = onDownloadProgress(intervalMillis = 100) { received += "first" }
            second = onDownloadProgress { received += "second" }
            uploaded = onUploadProgress(intervalMillis = 250) { received += "upload" }
        }.buildRequest()

        assertNotSame(first, second)
        assertEquals(100L, first.interval)
        assertEquals(500L, second.interval)
        assertEquals(listOf(first, second), request.downloadListeners().toList())
        assertEquals(listOf(uploaded), request.uploadListeners().toList())
        assertEquals(250L, uploaded.interval)
        request.downloadListeners().remove(first)
        request.downloadListeners().forEach { it.onProgress(Progress()) }
        assertEquals(listOf("second"), received)
    }
}
