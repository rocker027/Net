package com.drake.net.diagnostics

import com.drake.net.body.NetResponseBody
import com.drake.net.exception.NetErrorKind
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.request.Method
import okhttp3.Response
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** 每次執行單獨建立。傳輸完成後，仍由最外層入口決定是否成功交付。 */
internal class NetTrace(listener: NetEventListener, method: Method) {
    private val receiver = AtomicReference<NetEventListener?>(listener)
    private val id = ids.incrementAndGet()
    val started = System.nanoTime()
    private var attempts = 0
    private var bodyBytesRead: Long? = null
    private var conversionMillis: Long? = null
    val dns = Phase()
    val connect = Phase()
    val tls = Phase()
    val waitForHeaders = Phase()

    init {
        listener.notifySafely(NetEvent.Started(id, method))
    }

    fun attempt(previousCode: Int? = null) {
        receiver.get()?.notifySafely(NetEvent.Attempt(id, ++attempts, previousCode))
    }

    fun headers(response: Response) {
        val source = when {
            response.cacheResponse != null && response.networkResponse?.code == 304 -> ResponseSource.REVALIDATED
            response.networkResponse != null -> ResponseSource.NETWORK
            response.cacheResponse != null -> ResponseSource.CACHE
            else -> ResponseSource.UNKNOWN
        }
        receiver.get()?.notifySafely(NetEvent.Headers(id, response.code, source))
    }

    fun converted(response: Response, startedNanos: Long) {
        conversionMillis = elapsedMillis(startedNanos)
        bodyBytesRead = (response.body as? NetResponseBody)?.readByteCount
    }

    fun finish(failure: Throwable? = null) {
        val target = receiver.getAndSet(null) ?: return
        val timings = NetTimings(
            elapsedMillis(started), dns.millis, connect.millis, tls.millis,
            waitForHeaders.millis, conversionMillis
        )
        target.notifySafely(NetEvent.Finished(
            id, failure?.let(NetErrorKind::of), attempts, bodyBytesRead, timings,
            responseTooLarge = failure is ResponseTooLargeException
        ))
    }

    private fun elapsedMillis(start: Long) = (System.nanoTime() - start) / 1_000_000

    /** 監聽器沒有請求的控制權。其自身拋出的例外不可取代結果或阻止資源釋放。 */
    private fun NetEventListener.notifySafely(event: NetEvent) {
        try {
            onEvent(event)
        } catch (_: Exception) {
            // 診斷本身也不可記錄例外原文。
        }
    }

    private companion object {
        val ids = AtomicLong()
    }
}

/** OkHttp 每次重試、重新導向或改用另一個位址都可能再進入相同階段。 */
internal class Phase {
    private var started: Long? = null
    private var nanos: Long? = null
    val millis: Long? get() = nanos?.div(1_000_000)

    fun start() {
        started = System.nanoTime()
    }

    fun end() {
        val start = started ?: return
        nanos = (nanos ?: 0L) + (System.nanoTime() - start)
        started = null
    }
}
