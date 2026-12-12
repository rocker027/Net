package com.drake.net.body

import com.drake.net.component.Progress
import com.drake.net.interfaces.ProgressListener
import com.drake.net.tag.NetTag
import com.drake.net.scope.assertCollectable
import com.drake.net.scope.collectGarbageUntilWeakReferencesClear
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSink
import okio.blackholeSink
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentLinkedQueue

class DynamicProgressTest {
    private val listeners = ConcurrentLinkedQueue<ProgressListener>()

    @Test fun removingNullOrAMissingListenerDoesNotInvalidateOtherRegistrations() {
        val queue = NetTag.UploadListeners()
        val listener = object : ProgressListener() {
            override fun onProgress(p: Progress) = Unit
        }
        assertFalse(queue.remove(listener))
        queue.add(listener)
        val active = queue.registration(listener)
        // Java 的 Queue.remove(Object) 允許傳入 null。
        assertEquals(false, queue.javaClass.getMethod("remove", Any::class.java).invoke(queue, null))
        assertSame(active, queue.registration(listener))
        assertSame(listener, active.get())
        queue.clear()
        assertNull(active.get())
        assertTrue(queue.isEmpty())
    }

    @Test fun lateListenerSeesTransferTotal() {
        val body = ByteArray(16384).toResponseBody().toNetResponseBody(listeners)
        val received = mutableListOf<Progress>()
        body.source().use { source ->
            source.readByteArray(8192)
            listeners.add(object : ProgressListener(0) {
                override fun onProgress(p: Progress) { received.add(p) }
            })
            source.readByteArray()
        }
        val finish = received.single { it.finish }
        assertEquals(16384L, finish.totalByteCount)
        assertEquals(finish.totalByteCount, finish.currentByteCount)
    }

    @Test fun removedAndReattachedListenerGetsFreshStateWithoutResettingItsPeers() {
        val registered = NetTag.UploadListeners()
        val reattached = mutableListOf<Long>()
        val retained = mutableListOf<Long>()
        fun collect(target: MutableList<Long>) = object : ProgressListener(0) {
            override fun onProgress(p: Progress) { target.add(p.intervalByteCount) }
        }
        val listener = collect(reattached)
        registered.add(listener)
        registered.add(collect(retained))
        val upload = object : RequestBody() {
            override fun contentType() = null
            override fun contentLength() = 16_384L
            override fun writeTo(sink: BufferedSink) {
                sink.write(ByteArray(8_192)).emit()
                assertTrue(registered.remove(listener))
                registered.add(listener)
                sink.write(ByteArray(8_192))
            }
        }
        blackholeSink().buffer().use { upload.toNetRequestBody(registered).writeTo(it) }
        assertEquals(listOf(8_192L, 16_384L), reattached)
        assertEquals(listOf(8_192L, 8_192L), retained)
    }

    @Test fun removeAfterFirstProgressReleasesListener() {
        val upload = object : RequestBody() {
            override fun contentType() = null
            override fun contentLength() = 16384L
            override fun writeTo(sink: BufferedSink) {
                val removed = writeThenRemoveListener(sink)
                collectGarbageUntilWeakReferencesClear()
                assertCollectable(removed)
                sink.write(ByteArray(8192))
            }
        }
        blackholeSink().buffer().use { upload.toNetRequestBody(listeners).writeTo(it) }
    }

    private fun writeThenRemoveListener(sink: BufferedSink): WeakReference<ProgressListener> {
        var notified = false
        val listener = object : ProgressListener(0) {
            override fun onProgress(p: Progress) { notified = true }
        }
        listeners.add(listener)
        sink.write(ByteArray(8192)).emit()
        assertTrue(notified)
        assertTrue(listeners.remove(listener))
        return WeakReference<ProgressListener>(listener)
    }
}
