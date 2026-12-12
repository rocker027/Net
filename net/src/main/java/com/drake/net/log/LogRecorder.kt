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

package com.drake.net.log

import android.util.Log

/** 只輸出有限的傳輸資訊。舊版參數保留相容性，不將任意文字寫入 Logcat。 */
object LogRecorder {
    @JvmStatic
    @Volatile
    var enabled = true

    private var previousTime = 0L
    private val methods = setOf("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS", "TRACE")

    @JvmStatic
    @Synchronized
    fun generateId(): String {
        if (!enabled) return ""
        previousTime = maxOf(System.currentTimeMillis(), previousTime + 1)
        // 舊版 Android 的 Logcat 標籤最多 23 個字元。
        return previousTime.toString().takeLast(12)
    }

    @JvmStatic
    fun recordRequest(
        id: String,
        url: String,
        method: String,
        @Suppress("UNUSED_PARAMETER") headers: Map<String, List<String>>,
        @Suppress("UNUSED_PARAMETER") body: String?
    ) {
        if (!enabled) return
        log(id, MessageType.REQUEST_METHOD, method.takeIf { it in methods } ?: "OTHER")
        log(id, MessageType.REQUEST_URL, when {
            url.startsWith("https://", ignoreCase = true) -> "https://…"
            url.startsWith("http://", ignoreCase = true) -> "http://…"
            else -> "…"
        })
        log(id, MessageType.REQUEST_TIME, System.currentTimeMillis().toString())
    }

    @JvmStatic
    fun recordResponse(
        id: String,
        requestMillis: Long,
        code: Int,
        @Suppress("UNUSED_PARAMETER") headers: Map<String, List<String>>,
        @Suppress("UNUSED_PARAMETER") body: String?
    ) {
        if (enabled) finish(id, requestMillis, code)
    }

    @JvmStatic
    fun recordException(
        id: String,
        requestMillis: Long,
        code: Int?,
        @Suppress("UNUSED_PARAMETER") response: String?,
        @Suppress("UNUSED_PARAMETER") error: String?
    ) {
        if (!enabled) return
        log(id, MessageType.RESPONSE_ERROR, "Request failed")
        finish(id, requestMillis, code ?: -1)
    }

    private fun finish(id: String, started: Long, code: Int) {
        log(id, MessageType.RESPONSE_STATUS, code.toString())
        log(id, MessageType.RESPONSE_TIME, (System.currentTimeMillis() - started).toString())
        log(id, MessageType.RESPONSE_END, "-->")
    }

    private fun log(id: String, type: MessageType, message: String) {
        val safeId = id.takeIf { it.length == 12 && it.all { c -> c in '0'..'9' } } ?: "unknown"
        Log.d("OKPRFL_${safeId}_${type.type}", message)
    }
}
