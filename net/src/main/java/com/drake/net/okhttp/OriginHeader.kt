package com.drake.net.okhttp

import com.drake.net.exception.causes
import kotlinx.coroutines.TimeoutCancellationException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ProtocolException
import java.util.concurrent.CancellationException

private const val SENT_PLACEHOLDER = "redacted"
private const val UNSENT_PLACEHOLDER = "not-sent"
private const val TOKEN_SYMBOLS = "!#\$%&'*+-.^_`|~"
private val RESERVED_NAMES = listOf("Host", "Content-Length", "Transfer-Encoding", "Connection")

fun HttpUrl.isTrustedOrigin(origin: HttpUrl): Boolean =
    isHttps && origin.isHttps && host == origin.host && port == origin.port

fun OkHttpClient.Builder.addOriginHeader(
    name: String,
    vararg origins: HttpUrl,
    value: (Request) -> String?
): OkHttpClient.Builder {
    require(name.isHeaderToken()) { "origin header name is not a valid HTTP token" }
    require(RESERVED_NAMES.none { it.equals(name, ignoreCase = true) }) {
        "origin header '$name' is managed by OkHttp"
    }
    require(origins.isNotEmpty() && origins.all { it.isHttps }) {
        "origin header '$name' requires HTTPS origins"
    }
    require(networkInterceptors().none { it is OriginHeaderInterceptor && it.name.equals(name, true) }) {
        "origin header '$name' is already registered"
    }
    return addNetworkInterceptor(OriginHeaderInterceptor(name, origins.toList(), value))
}

private fun String.isHeaderToken(): Boolean =
    isNotEmpty() && all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in TOKEN_SYMBOLS }

private class OriginHeaderInterceptor(
    val name: String,
    private val origins: List<HttpUrl>,
    private val value: (Request) -> String?
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val stripped = chain.request().newBuilder().removeHeader(name).build()
        val provided = if (chain.isEligible()) usableValue(chain.request()) else null
        val outgoing = if (provided == null) stripped else stripped.newBuilder().header(name, provided).build()
        val response = chain.proceed(outgoing)
        if (!isListed(outgoing.url)) return response
        return response.withPlaceholder(if (provided == null) UNSENT_PLACEHOLDER else SENT_PLACEHOLDER)
    }

    private fun Response.withPlaceholder(placeholder: String): Response =
        newBuilder().request(request.newBuilder().header(name, placeholder).build()).build()

    private fun Interceptor.Chain.isEligible(): Boolean =
        isListed(request().url) && isListed(call().request().url) && connection()?.handshake() != null

    private fun isListed(url: HttpUrl): Boolean = origins.any { url.isTrustedOrigin(it) }

    private fun usableValue(request: Request): String? {
        val candidate = provide(request) ?: return null
        return if (candidate.all { it == ' ' || it == '\t' }) null else verified(candidate)
    }

    private fun provide(request: Request): String? = try {
        value(request)
    } catch (e: Exception) {
        if (e is InterruptedException) Thread.currentThread().interrupt()
        throw ProtocolException("origin header '$name' provider failed").apply { initCause(failureCause(e)) }
    }

    private fun failureCause(error: Exception): Throwable {
        val cancellation = error.causes().firstOrNull { it is CancellationException }
        if (cancellation !is TimeoutCancellationException) return error
        return IOException("origin header '$name' provider timed out").apply { addSuppressed(error) }
    }

    private fun verified(candidate: String): String {
        if (candidate.any { it != '\t' && it !in ' '..'~' }) {
            throw ProtocolException("origin header '$name' has a value with forbidden characters")
        }
        return candidate
    }
}
