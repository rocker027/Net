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

package com.drake.net.okhttp

import com.drake.net.NetConfig
import com.drake.net.convert.NetConverter
import com.drake.net.interceptor.NetOkHttpInterceptor
import com.drake.net.interceptor.RequestInterceptor
import com.drake.net.interfaces.NetDialogFactory
import com.drake.net.interfaces.NetErrorHandler
import com.drake.net.utils.platformTrustManager
import com.drake.net.utils.chooseTrustManager
import com.drake.net.utils.prepareKeyManager
import com.drake.net.utils.prepareTrustManager
import okhttp3.OkHttpClient
import java.io.InputStream
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * 开启日志
 * @param enabled 是否启用日志
 * @param tag 日志标签
 */
fun OkHttpClient.Builder.setDebug(enabled: Boolean, tag: String = NetConfig.TAG) = apply {
    NetConfig.debug = enabled
    NetConfig.TAG = tag
}

/**
 * Net要求经过该函数处理创建特殊的OkHttpClient
 */
fun OkHttpClient.Builder.toNetOkhttp() = apply {
    val interceptors = interceptors()
    if (!interceptors.contains(NetOkHttpInterceptor)) {
        addInterceptor(NetOkHttpInterceptor)
    }
}


/** null 使用平台信任庫。指定用戶端金鑰時必須同時提供 BKS 與密碼。 */
fun OkHttpClient.Builder.setSSLCertificate(
    trustManager: X509TrustManager?,
    bksFile: InputStream? = null,
    password: String? = null,
) = configureTls(bksFile, password) { trustManager ?: platformTrustManager() }

private inline fun OkHttpClient.Builder.configureTls(
    bksFile: InputStream?,
    password: String?,
    manager: () -> X509TrustManager
) = apply {
    bksFile.use {
        val trust = manager()
        val context = SSLContext.getInstance("TLS")
        context.init(prepareKeyManager(it, password), arrayOf(trust), null)
        sslSocketFactory(context.socketFactory, trust)
    }
}

/**
 * 配置仅信任指定证书，证书为空或无法解析时抛出异常
 * @param certificates 含有服务端公钥的证书校验服务端证书
 * @param bksFile  客户端使用bks证书校验服务端证书
 * @param password bks证书的密码
 */
fun OkHttpClient.Builder.setSSLCertificate(
    vararg certificates: InputStream,
    bksFile: InputStream? = null,
    password: String? = null
) = configureTls(bksFile, password) {
    checkNotNull(chooseTrustManager(prepareTrustManager(*certificates))) {
        "No X509TrustManager available for the provided certificates"
    }
}

/** 舊入口保留二進位相容性，恢復平台憑證驗證與 OkHttp 主機名稱驗證。 */
@Deprecated("Use the default TLS settings or setSSLCertificate with an explicit CA")
fun OkHttpClient.Builder.trustSSLCertificate() = apply {
    hostnameVerifier(OkHttpClient().hostnameVerifier)
    setSSLCertificate(trustManager = null)
}

/**
 * 转换器
 */
fun OkHttpClient.Builder.setConverter(converter: NetConverter) = apply {
    NetConfig.converter = converter
}

/**
 * 添加轻量级的请求拦截器, 可以在每次请求之前修改参数或者客户端配置
 * 该拦截器不同于OkHttp的Interceptor无需处理请求动作
 */
fun OkHttpClient.Builder.setRequestInterceptor(interceptor: RequestInterceptor) = apply {
    NetConfig.requestInterceptor = interceptor
}

/**
 * 全局错误处理器
 */
fun OkHttpClient.Builder.setErrorHandler(handler: NetErrorHandler) = apply {
    NetConfig.errorHandler = handler
}

/**
 * 请求对话框构建工厂
 */
fun OkHttpClient.Builder.setDialogFactory(dialogFactory: NetDialogFactory) = apply {
    NetConfig.dialogFactory = dialogFactory
}
