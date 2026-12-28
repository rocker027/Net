package com.drake.net.result

import com.drake.net.exception.HttpFailureException
import com.drake.net.exception.HttpResponseException
import com.drake.net.exception.NetConnectException
import com.drake.net.exception.NetErrorKind
import com.drake.net.exception.NetException
import com.drake.net.exception.NetUnknownHostException
import com.drake.net.exception.NetworkingException
import com.drake.net.exception.ResponseException
import com.drake.net.exception.causes
import com.drake.net.interceptor.TRANSIENT_HTTP_CODES
import okhttp3.Response
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

fun <E : Throwable> NetFailure.findCause(type: Class<E>): E? =
    cause.causes().firstOrNull(type::isInstance)?.let(type::cast)

inline fun <reified E : Throwable> NetFailure.findCause(): E? = findCause(E::class.java)

val NetFailure.businessTag: Any?
    get() = findCause<ResponseException>()?.tag

val NetFailure.isRetryable: Boolean
    get() = when (kind) {
        NetErrorKind.TIMEOUT -> true
        NetErrorKind.HTTP_CLIENT, NetErrorKind.HTTP_SERVER -> httpCode in TRANSIENT_HTTP_CODES
        NetErrorKind.NETWORK -> cause.isTransientNetworkFailure()
        NetErrorKind.PARSE, NetErrorKind.DOWNLOAD -> cause.causes().any { it is SocketTimeoutException }
        else -> false
    }

val NetFailure.retryAfterMillis: Long?
    get() = findCause<HttpResponseException>()?.response?.retryAfterMillis(System.currentTimeMillis())

internal fun Response.retryAfterMillis(nowMillis: Long): Long? {
    val header = header("Retry-After") ?: return null
    if (header.isNotEmpty() && header.all { it in '0'..'9' }) {
        return header.toLongOrNull()?.takeIf { it <= Long.MAX_VALUE / 1000 }?.times(1000)
    }
    return headers.getDate("Retry-After")?.let { maxOf(0L, it.time - nowMillis) }
}

private fun Throwable.isTransientNetworkFailure(): Boolean {
    val chain = causes().toList()
    if (chain.any { it.isPermanentIoFailure() }) return false
    if (this is NetConnectException || this is NetUnknownHostException || this is NetworkingException) return true
    val transport = chain.firstOrNull { it !is HttpFailureException }
    return transport is IOException && transport !is NetException
}

private fun Throwable.isPermanentIoFailure(): Boolean = this is SSLPeerUnverifiedException ||
    this is CertificateException || this is ProtocolException ||
    this is UnknownServiceException || this is FileNotFoundException
