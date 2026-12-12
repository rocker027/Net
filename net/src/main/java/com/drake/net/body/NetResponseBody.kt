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
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.ResponseBody
import okio.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentLinkedQueue

class NetResponseBody(
    private val body: ResponseBody,
    private val progressListeners: ConcurrentLinkedQueue<ProgressListener>? = null,
    private val complete: (() -> Unit)? = null
) : ResponseBody() {

    /** 讓分組競速保留仍在讀取中的勝出請求。 */
    internal var ownerCall: Call? = null

    private val completed = AtomicBoolean(false)
    internal var readByteCount = 0L
        private set
    private val progress = Progress()
    private val bufferedSource by lazy { body.source().toProgress().buffer() }
    private val contentLength by lazy { body.contentLength() }

    override fun contentType(): MediaType? {
        return body.contentType()
    }

    override fun contentLength(): Long {
        return contentLength
    }

    override fun source(): BufferedSource {
        return bufferedSource
    }

    private fun completeOnce(failure: Throwable? = null) {
        if (!completed.compareAndSet(false, true)) return
        ownerCall = null
        try {
            complete?.invoke()
        } catch (completionFailure: Throwable) {
            if (failure == null) throw completionFailure
            if (completionFailure !== failure) failure.addSuppressed(completionFailure)
        }
    }

    private fun Source.toProgress() = object : ForwardingSource(this) {
        override fun close() {
            try {
                super.close()
            } catch (e: Throwable) {
                completeOnce(e)
                throw e
            }
            completeOnce()
        }

        @Throws(IOException::class)
        override fun read(sink: Buffer, byteCount: Long): Long {
            try {
                val bytesRead = super.read(sink, byteCount)
                if (bytesRead > 0) readByteCount += bytesRead
                if (!progressListeners.isNullOrEmpty()) {
                    val currentElapsedTime = SystemClock.elapsedRealtime()
                    // 監聽器共用同一個累計 progress：先固定本次狀態，避免第一個監聽器設定 finish 後其餘監聽器收不到完成事件；回呼交出快照
                    val wasFinished = progress.finish
                    val reachedEnd = readByteCount == contentLength || bytesRead == -1L
                    for (progressListener in progressListeners) {
                        progressListener.intervalByteCount += if (bytesRead != -1L) bytesRead else 0
                        val currentInterval = currentElapsedTime - progressListener.elapsedTime
                        if (!wasFinished && (reachedEnd || currentInterval >= progressListener.interval)) {
                            if (reachedEnd) {
                                progress.finish = true
                            }
                            progressListener.onProgress(
                                progress.apply {
                                    currentByteCount = readByteCount
                                    totalByteCount = contentLength
                                    intervalByteCount = progressListener.intervalByteCount
                                    intervalTime = currentInterval
                                }.snapshot()
                            )
                            progressListener.elapsedTime = currentElapsedTime
                            progressListener.intervalByteCount = 0L
                        }
                    }
                }
                if (bytesRead == -1L) completeOnce()
                return bytesRead
            } catch (e: Throwable) {
                completeOnce(e)
                throw e
            }
        }
    }
}
