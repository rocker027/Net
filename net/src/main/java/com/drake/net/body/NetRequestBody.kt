/*
 * MIT License
 *
 * Copyright (c) 2023 劉強東 https://github.com/liangjingkanji
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.drake.net.body

import android.os.SystemClock
import com.drake.net.component.Progress
import com.drake.net.interfaces.ProgressListener
import com.drake.net.tag.NetTag
import okhttp3.MediaType
import okhttp3.RequestBody
import okio.*
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentLinkedQueue

class NetRequestBody(
    private val body: RequestBody,
    private val progressListeners: ConcurrentLinkedQueue<ProgressListener>? = null
) : RequestBody() {

    private val contentLength by lazy { body.contentLength() }

    override fun contentType(): MediaType? {
        return body.contentType()
    }

    override fun isOneShot(): Boolean = body.isOneShot()

    override fun isDuplex(): Boolean = body.isDuplex()

    internal fun canReplayBody(): Boolean = body.canReplay()

    @Throws(IOException::class)
    override fun contentLength(): Long {
        return contentLength
    }

    @Throws(IOException::class)
    override fun writeTo(sink: BufferedSink) {
        if (sink is Buffer ||
            sink.toString().contains("com.android.tools.profiler.support.network.HttpTracker\$OutputStreamTracker")) {
            body.writeTo(sink)
            return
        }

        // 同一個 body 可能因重新導向或重試而寫入多次，每次傳輸獨立計數。
        val transfer = UploadSink(sink)
        val bufferedSink = transfer.buffer()
        body.writeTo(bufferedSink)
        // Duplex 可在 writeTo 返回後繼續寫入；一般 body 成功沖出緩衝後才完成。
        if (isDuplex()) return
        bufferedSink.flush()
        transfer.finish()
    }

    private inner class UploadSink(sink: Sink) : ForwardingSink(sink) {
        private val startedAt = SystemClock.elapsedRealtime()
        private val updates = mutableListOf<UploadUpdate>()
        private var written = 0L

        override fun write(source: Buffer, byteCount: Long) {
            super.write(source, byteCount)
            written += byteCount
            if (progressListeners.isNullOrEmpty()) {
                updates.clear()
                return
            }
            if (written == contentLength) {
                if (isDuplex()) finish()
            } else {
                report(finished = false)
            }
        }

        fun finish() {
            if (progressListeners.isNullOrEmpty()) return
            if (contentLength == -1L || written == contentLength) report(finished = true)
        }

        private fun report(finished: Boolean) {
            val now = SystemClock.elapsedRealtime()
            updates.removeAll { it.listener.get() == null }
            for (listener in progressListeners.orEmpty()) {
                val update = updates.firstOrNull { it.listener.get() === listener } ?: run {
                    val registration = (progressListeners as? NetTag.UploadListeners)?.registration(listener)
                        ?: WeakReference(listener)
                    UploadUpdate(registration, startedAt).also { updates.add(it) }
                }
                val progress = update.progress
                val bytes = written - progress.currentByteCount
                val interval = now - update.lastTime
                // 保留監聽器公開欄位的觀察行為，計算仍以此次傳輸自己的狀態為準。
                listener.intervalByteCount = bytes
                if (!finished && interval < listener.interval) continue
                progress.intervalByteCount = bytes
                progress.intervalTime = interval
                progress.currentByteCount = written
                progress.totalByteCount = contentLength
                progress.finish = finished
                listener.onProgress(progress.snapshot())
                update.lastTime = now
                listener.elapsedTime = now
                listener.intervalByteCount = 0L
            }
        }
    }

    // 各監聽器的節流時間和上次位元組數只屬於本次傳輸，重送不沿用失敗時的狀態。
    private class UploadUpdate(val listener: WeakReference<ProgressListener>, startedAt: Long) {
        val progress = Progress(startedAt)
        var lastTime = startedAt
    }
}
