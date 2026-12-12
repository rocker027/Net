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
package com.drake.net.utils

import com.drake.net.Net
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.*


object Https {
    @Deprecated("Use OkHttp's default hostname verifier")
    var UnSafeHostnameVerifier: HostnameVerifier = OkHttpClient().hostnameVerifier

    @Deprecated("Use the platform trust manager or configure explicit certificates")
    var UnSafeTrustManager: X509TrustManager = platformTrustManager()
}

internal fun platformTrustManager(): X509TrustManager {
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(null as KeyStore?)
    return checkNotNull(chooseTrustManager(factory.trustManagers)) {
        "No platform X509TrustManager available"
    }
}

internal fun prepareKeyManager(bksFile: InputStream?, password: String?): Array<KeyManager>? {
    if (bksFile == null && password == null) return null
    require(bksFile != null && !password.isNullOrBlank()) {
        "Both a client key store and password are required"
    }
    val secret = password.toCharArray()
    try {
        val store = KeyStore.getInstance("BKS")
        store.load(bksFile, secret)
        require(store.aliases().asSequence().any { store.isKeyEntry(it) && !store.getCertificateChain(it).isNullOrEmpty() }) {
            "Client key store has no private key with a certificate chain"
        }
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(store, secret)
        return factory.keyManagers
    } finally {
        secret.fill('\u0000')
    }
}

internal fun prepareTrustManager(vararg certificates: InputStream?): Array<TrustManager> {
    require(certificates.isNotEmpty()) { "At least one certificate is required" }
    try {
        val certificateFactory = CertificateFactory.getInstance("X.509")
        // 创建一个默认类型的KeyStore，存储我们信任的证书
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null)
        for ((index, certStream) in certificates.withIndex()) {
            val certificateAlias = (index).toString()
            // 证书工厂根据证书文件的流生成证书 cert
            val cert = certificateFactory.generateCertificate(requireNotNull(certStream) {
                "Certificate at index $index is null"
            })
            // 将cert作为可信证书放入到keyStore中
            keyStore.setCertificateEntry(certificateAlias, cert)
        }
        // 我们创建一个默认类型的TrustManagerFactory
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        // 用我们之前的keyStore实例初始化TrustManagerFactory，这样tmf就会信任keyStore中的证书
        tmf.init(keyStore)
        // 通过tmf获取TrustManager数组，TrustManager也会信任keyStore中的证书
        return tmf.trustManagers
    } finally {
        // 解析失败也必须关闭全部输入，并让原始异常交给调用者，不能退回信任所有证书。
        certificates.forEach { certStream ->
            try {
                certStream?.close()
            } catch (e: IOException) {
                Net.debug(e)
            }
        }
    }
}

internal fun chooseTrustManager(trustManagers: Array<TrustManager>): X509TrustManager? {
    for (trustManager in trustManagers) {
        if (trustManager is X509TrustManager) {
            return trustManager
        }
    }
    return null
}
