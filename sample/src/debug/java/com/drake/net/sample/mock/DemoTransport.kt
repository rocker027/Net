package com.drake.net.sample.mock

import android.content.Context
import com.chuckerteam.chucker.api.ChuckerInterceptor
import com.drake.net.sample.constants.Api
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.Closeable
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** 開發版在第一次示範請求時綁定本機隨機埠，不對區域網路開放。 */
internal fun OkHttpClient.Builder.installDemoTransport(context: Context): Closeable {
    installDemoRetry()
    val server = lazy {
        MockWebServer().apply {
            val service = this
            bodyLimit = 0L
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    // 測試工具預設會把每次請求放進佇列，長時間輪詢不需保留歷史。
                    service.takeRequest(0, TimeUnit.MILLISECONDS)
                    val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                    val demo = context.demoResponse(url, request.method.orEmpty())
                    return MockResponse().setResponseCode(demo.status)
                        .setHeader("Content-Type", demo.type)
                        .setHeader("Cache-Control", demo.cacheControl)
                        .apply { demo.retryAfter?.let { setHeader("Retry-After", it) } }
                        .setHeadersDelay(demo.headersDelayMillis, TimeUnit.MILLISECONDS)
                        .setBodyDelay(demo.delayMillis, TimeUnit.MILLISECONDS)
                        .setBody(demo.text)
                }
            }
            start(InetAddress.getByName("127.0.0.1"), 0)
        }
    }
    val chucker = ChuckerInterceptor.Builder(context)
        .redactHeaders(setOf("Authorization", "Cookie", "Set-Cookie", "token"))
        .alwaysReadResponseBody(false)
        .build()
    addInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        // 通知欄只示範不含自訂標頭、查詢或內容的固定本機請求。
        if (url.isDemo() && url.encodedPath == Api.TEXT && url.query == null && url.fragment == null &&
            url.username.isEmpty() && url.password.isEmpty() && request.method == "GET" && request.headers.size == 0
        ) chucker.intercept(chain) else chain.proceed(request)
    }
    addInterceptor { chain ->
        val request = chain.request()
        if (!request.url.isDemo()) return@addInterceptor chain.proceed(request)
        val local = request.url.newBuilder().scheme("http").host("127.0.0.1").port(server.value.port)
            .username("").password("").build()
        chain.proceed(request.newBuilder().url(local).removeHeader("Authorization")
            .removeHeader("Cookie").removeHeader("token").build())
    }
    return Closeable { if (server.isInitialized()) server.value.shutdown() }
}
