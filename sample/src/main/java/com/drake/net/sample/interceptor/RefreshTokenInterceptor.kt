package com.drake.net.sample.interceptor

import com.drake.net.Net
import com.drake.net.exception.ResponseException
import com.drake.net.sample.constants.Api
import com.drake.net.sample.constants.UserConfig
import com.drake.net.sample.model.TokenModel
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/** 應用層更新示例。搭配 GlobalHeaderInterceptor，逐跳限制送出憑證的來源。 */
class RefreshTokenInterceptor : Interceptor {
    private val origin = Api.HOST.toHttpUrl()
    private val refreshUrl = origin.newBuilder().encodedPath(Api.Token).build()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.isTrustedOrigin(origin) || request.url.encodedPath == Api.Token ||
            (request.method != "GET" && request.method != "HEAD") || request.body != null
        ) return chain.proceed(request)

        val original = synchronized(UserConfig) {
            if (UserConfig.isLogin) UserConfig.token.takeIf { it.isNotBlank() } else null
        } ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (response.code != 401 || !response.request.url.isTrustedOrigin(origin) ||
            response.request.url.encodedPath == Api.Token
        ) return response

        val retry = synchronized(RefreshTokenInterceptor::class.java) {
            if (!UserConfig.isLogin || UserConfig.token != original) return response
            response.close()
            val refreshed = Net.get(refreshUrl.toString()).execute<TokenModel>()
            // 等待刷新時不阻擋登出。寫回前以同一把鎖核對，避免蓋掉已切換的登入值。
            synchronized(UserConfig) {
                if (!UserConfig.isLogin || UserConfig.token != original || refreshed.isExpired ||
                    refreshed.token.isBlank() || refreshed.token.any { it !in '!'..'~' }
                ) throw ResponseException(response, "登录状态失效")
                UserConfig.token = refreshed.token
            }
            request.newBuilder().header("token", refreshed.token).build()
        }
        return chain.proceed(retry)
    }
}
