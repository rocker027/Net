package com.drake.net.convert

import com.drake.net.NetConfig
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.response.closeOnConversionFailure
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer

/** 固定本次請求的設定。即使明確停用，也不能在讀取時回退到新的全域上限。 */
internal class WholeBodyLimit(val bytes: Long?) {
    init {
        require(bytes == null || bytes >= 0) { "maxResponseBodyBytes must be non-negative" }
    }
}

/** 只在即將整包讀取時套用，保留 OkHttp 的字元集、BOM 和長度一致性檢查。 */
internal fun Response.wholeBody(): ResponseBody? {
    val original = body ?: return null
    val limit = (request.tag(WholeBodyLimit::class.java) ?: NetConfig.responseLimit).bytes
        ?: return original
    val length = original.contentLength()
    if (length > limit) {
        val failure = ResponseTooLargeException(this, limit)
        closeOnConversionFailure(failure)
        throw failure
    }

    // 透明解壓後通常沒有長度。即使有，也必須限制交給轉換器的實際位元組。
    val bounded = object : ForwardingSource(original.source()) {
        private var remaining = limit

        override fun read(sink: Buffer, byteCount: Long): Long {
            // 最多多讀一個位元組辨認 EOF。只在 remaining < byteCount 時加一以避免溢位。
            val requested = if (remaining < byteCount) remaining + 1 else byteCount
            val count = super.read(sink, requested)
            if (count > remaining) throw ResponseTooLargeException(this@wholeBody, limit)
            if (count > 0) remaining -= count
            return count
        }
    }
    return bounded.buffer().asResponseBody(original.contentType(), length)
}
