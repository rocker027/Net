package com.drake.net.internal

import com.drake.net.NetConfig
import com.drake.net.diagnostics.NetTrace
import com.drake.net.diagnostics.TimingListener
import com.drake.net.request.BaseRequest
import com.drake.net.request.kType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.reflect.KType

/** 可變 request 可依序重用，但每次執行都有獨立的 Call 和診斷狀態。 */
@PublishedApi
internal class NetCall(builder: BaseRequest, kotlinType: KType? = null) {
    private val trace: NetTrace?
    private val call: Call

    init {
        NetConfig.requestInterceptor?.interceptor(builder)
        if (kotlinType != null) builder.okHttpRequest.kType = kotlinType
        trace = builder.diagnostics?.let { NetTrace(it, builder.method) }
        try {
            val request = builder.buildRequest()
            val client = builder.okHttpClient
            call = if (trace == null) client.newCall(request) else {
                val factory = client.eventListenerFactory
                client.newBuilder().eventListenerFactory { TimingListener(factory.create(it), trace) }
                    .build().newCall(request.newBuilder().tag(NetTrace::class.java, trace).build())
            }
        } catch (failure: Throwable) {
            trace?.finish(failure)
            throw failure
        }
    }

    fun <T> execute(convert: (Response) -> T): T = complete {
        trace?.attempt()
        deliver(call.execute(), convert)
    }

    suspend fun <T> await(convert: (Response) -> T): T = complete { awaitForDelivery(convert) }

    /** 切回呼叫端的路徑由 awaitOnIo 負責 finish。 */
    suspend fun <T> awaitForDelivery(convert: (Response) -> T): T {
        trace?.attempt()
        return call.executeCancellable { deliver(it, convert) }
    }

    private fun <T> deliver(response: Response, convert: (Response) -> T): T {
        val active = trace ?: return convert(response)
        active.headers(response)
        val started = System.nanoTime()
        try {
            return convert(response)
        } finally {
            active.converted(response, started)
        }
    }

    private inline fun <T> complete(block: () -> T): T = try {
        block().also { finish() }
    } catch (failure: Throwable) {
        finish(failure)
        throw failure
    }

    fun finish(failure: Throwable? = null) {
        if (trace != null) trace.finish(failure?.let { call.deliveryFailure(trace.started, it) })
    }

    fun enqueue(callback: Callback): Call {
        try {
            trace?.attempt()
            call.enqueue(if (trace == null) callback else object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    finish(e)
                    callback.onFailure(call, e)
                }

                override fun onResponse(call: Call, response: Response) {
                    trace.headers(response)
                    finish()
                    callback.onResponse(call, response)
                }
            })
            return call
        } catch (failure: Throwable) {
            finish(failure)
            throw failure
        }
    }
}
