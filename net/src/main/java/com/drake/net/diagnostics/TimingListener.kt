package com.drake.net.diagnostics

import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy

/** 保留 App 的 OkHttp 4.10 監聽器。這裡只量測階段，不從 callEnd 推論 Net 交付結果。 */
internal class TimingListener(
    private val delegate: EventListener,
    private val trace: NetTrace
) : EventListener() {
    override fun dnsStart(call: Call, domainName: String) {
        trace.dns.start()
        delegate.dnsStart(call, domainName)
    }

    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
        trace.dns.end()
        delegate.dnsEnd(call, domainName, inetAddressList)
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        trace.connect.start()
        delegate.connectStart(call, inetSocketAddress, proxy)
    }

    override fun secureConnectStart(call: Call) {
        trace.tls.start()
        delegate.secureConnectStart(call)
    }

    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        trace.tls.end()
        delegate.secureConnectEnd(call, handshake)
    }

    override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) {
        trace.connect.end()
        delegate.connectEnd(call, inetSocketAddress, proxy, protocol)
    }

    override fun connectFailed(
        call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException
    ) {
        trace.tls.end()
        trace.connect.end()
        delegate.connectFailed(call, inetSocketAddress, proxy, protocol, ioe)
    }

    override fun requestHeadersEnd(call: Call, request: Request) {
        if (request.body == null) trace.waitForHeaders.start()
        delegate.requestHeadersEnd(call, request)
    }

    override fun requestBodyEnd(call: Call, byteCount: Long) {
        trace.waitForHeaders.start()
        delegate.requestBodyEnd(call, byteCount)
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        trace.waitForHeaders.end()
        delegate.responseHeadersEnd(call, response)
    }

    override fun responseFailed(call: Call, ioe: IOException) {
        trace.waitForHeaders.end()
        delegate.responseFailed(call, ioe)
    }

    override fun callStart(call: Call) = delegate.callStart(call)
    override fun callEnd(call: Call) = delegate.callEnd(call)
    override fun callFailed(call: Call, ioe: IOException) = delegate.callFailed(call, ioe)
    override fun canceled(call: Call) = delegate.canceled(call)
    override fun proxySelectStart(call: Call, url: HttpUrl) = delegate.proxySelectStart(call, url)
    override fun proxySelectEnd(call: Call, url: HttpUrl, proxies: List<Proxy>) =
        delegate.proxySelectEnd(call, url, proxies)
    override fun connectionAcquired(call: Call, connection: Connection) = delegate.connectionAcquired(call, connection)
    override fun connectionReleased(call: Call, connection: Connection) = delegate.connectionReleased(call, connection)
    override fun requestHeadersStart(call: Call) = delegate.requestHeadersStart(call)
    override fun requestBodyStart(call: Call) = delegate.requestBodyStart(call)
    override fun requestFailed(call: Call, ioe: IOException) = delegate.requestFailed(call, ioe)
    override fun responseHeadersStart(call: Call) = delegate.responseHeadersStart(call)
    override fun responseBodyStart(call: Call) = delegate.responseBodyStart(call)
    override fun responseBodyEnd(call: Call, byteCount: Long) = delegate.responseBodyEnd(call, byteCount)
    override fun satisfactionFailure(call: Call, response: Response) = delegate.satisfactionFailure(call, response)
    override fun cacheHit(call: Call, response: Response) = delegate.cacheHit(call, response)
    override fun cacheMiss(call: Call) = delegate.cacheMiss(call)
    override fun cacheConditionalHit(call: Call, cachedResponse: Response) =
        delegate.cacheConditionalHit(call, cachedResponse)
}
