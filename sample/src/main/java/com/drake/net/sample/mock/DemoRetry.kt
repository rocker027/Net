package com.drake.net.sample.mock

import com.drake.net.interceptor.RetryInterceptor
import com.drake.net.sample.constants.Api
import com.drake.net.sample.modern.DemoScenario
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** 只為本機弱網範例加上重試，嘗試次數由各自的 Call 持有，不跨畫面共用。 */
internal fun OkHttpClient.Builder.installDemoRetry() {
    val scenarios = setOf(
        DemoScenario.RETRY_SUCCESS.name, DemoScenario.RETRY_AFTER.name, DemoScenario.CALL_TIMEOUT.name
    )
    addInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        if (request.method != "GET" || !url.isDemo() || url.encodedPath != Api.MODERN ||
            url.queryParameter("scenario") !in scenarios
        ) return@addInterceptor chain.proceed(request)

        RetryInterceptor(2).intercept(object : Interceptor.Chain by chain {
            private var attempt = 0

            override fun proceed(request: Request): Response {
                val target = url.newBuilder().setQueryParameter("attempt", (++attempt).toString()).build()
                return chain.proceed(request.newBuilder().url(target).build())
            }
        })
    }
}
