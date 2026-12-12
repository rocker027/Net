package com.drake.net.sample.mock

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.blackholeSink
import okio.buffer
import java.io.Closeable
import java.io.InterruptedIOException

/** 發行版直接使用本機範例資料，不啟動 HTTP 伺服器或記錄請求。 */
internal fun OkHttpClient.Builder.installDemoTransport(context: Context): Closeable {
    installDemoRetry()
    addInterceptor { chain ->
        val request = chain.request()
        if (!request.url.isDemo()) return@addInterceptor chain.proceed(request)
        request.body?.let { body -> blackholeSink().buffer().use { body.writeTo(it) } }
        val demo = context.demoResponse(request.url, request.method)
        var remaining = demo.headersDelayMillis + demo.delayMillis
        while (remaining > 0) {
            if (chain.call().isCanceled()) throw InterruptedIOException("Canceled")
            val slice = minOf(remaining, 50L)
            Thread.sleep(slice)
            remaining -= slice
        }
        if (chain.call().isCanceled()) throw InterruptedIOException("Canceled")
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(demo.status).message("Local sample")
            .header("Cache-Control", demo.cacheControl)
            .apply { demo.retryAfter?.let { header("Retry-After", it) } }
            .body(demo.text.toResponseBody(demo.type.toMediaType())).build()
    }
    return Closeable { /* 程式內回應沒有常駐資源。 */ }
}
