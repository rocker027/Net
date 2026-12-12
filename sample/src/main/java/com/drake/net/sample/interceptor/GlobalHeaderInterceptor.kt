package com.drake.net.sample.interceptor

import com.drake.net.sample.constants.Api
import com.drake.net.sample.constants.UserConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/** 必須以 addNetworkInterceptor 註冊，讓重新導向及重送都重新驗證目的地。 */
class GlobalHeaderInterceptor(
    private val origin: HttpUrl = Api.HOST.toHttpUrl(),
    private val loggedIn: () -> Boolean = { UserConfig.isLogin },
    private val currentToken: () -> String = { UserConfig.token }
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val headers = request.newBuilder().header("client", "Android").removeHeader("token")
        if (request.url.isTrustedOrigin(origin)) {
            val token = synchronized(UserConfig) { if (loggedIn()) currentToken() else null }
            if (!token.isNullOrBlank() && token.all { it in '!'..'~' }) headers.header("token", token)
        }
        return chain.proceed(headers.build())
    }
}
