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

package com.drake.net.interceptor

import com.drake.net.log.LogRecorder
import com.drake.net.response.closeOnConversionFailure
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** 僅記錄方法、協定、時間和狀態。預設不讀取內容，舊有預覽上限只適用於省略提示。 */
open class LogRecordInterceptor @JvmOverloads constructor(
    var enabled: Boolean,
    var requestByteCount: Long = 1024 * 1024,
    var responseByteCount: Long = 1024 * 1024 * 4
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!enabled || !LogRecorder.enabled) return chain.proceed(request)

        val id = LogRecorder.generateId()
        val started = System.currentTimeMillis()
        LogRecorder.recordRequest(id, request.url.scheme + "://", request.method, emptyMap(), getRequestLog(request))
        val response = try {
            chain.proceed(request)
        } catch (e: Exception) {
            LogRecorder.recordException(id, started, -1, null, null)
            throw e
        }
        try {
            LogRecorder.recordResponse(id, started, response.code, emptyMap(), getResponseLog(response))
            return response
        } catch (failure: Throwable) {
            response.closeOnConversionFailure(failure)
            throw failure
        }
    }

    protected open fun getRequestLog(request: Request): String? =
        if (request.body == null) null else omitted(requestByteCount)

    protected open fun getResponseLog(response: Response): String? =
        if (response.body == null) null else omitted(responseByteCount)

    private fun omitted(limit: Long) = "omitted".takeIf { limit < 0 || limit >= it.length }
}
