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

package com.drake.net.body

import com.drake.net.interfaces.ProgressListener
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okio.Buffer
import okio.ByteString
import okio.Sink
import okio.Timeout
import okio.buffer
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.regex.Pattern

fun RequestBody.toNetRequestBody(listeners: ConcurrentLinkedQueue<ProgressListener>? = null) = NetRequestBody(this, listeners)

fun ResponseBody.toNetResponseBody(
    listeners: ConcurrentLinkedQueue<ProgressListener>? = null, complete: (() -> Unit)? = null
) = NetResponseBody(this, listeners, complete)

/** OkHttp 4.10 的 MultipartBody 不会汇总 part 的一次性／双工标记，必须逐层检查。 */
internal fun RequestBody.canReplay(): Boolean {
    if (isOneShot() || isDuplex()) return false
    return when (this) {
        is MultipartBody -> parts.all { it.body.canReplay() }
        is NetRequestBody -> canReplayBody()
        else -> true
    }
}

/**
 * 复制一段指定长度的字符串内容
 * @param byteCount 复制的字节长度, 允许超过实际长度, 如果-1则返回完整的字符串内容
 */
fun RequestBody.peekBytes(byteCount: Long = 1024 * 1024): ByteString {
    if (byteCount == 0L) return ByteString.EMPTY
    val result = Buffer()
    if (byteCount == -1L) {
        writeTo(result)
        return result.readByteString()
    }
    require(byteCount > 0) { "byteCount must be non-negative or -1" }
    val limitReached = IOException("Preview complete")
    val sink = object : Sink {
        override fun timeout() = Timeout.NONE
        override fun close() = Unit
        override fun flush() = Unit
        override fun write(source: Buffer, byteCount: Long) {
            result.write(source, minOf(limit - result.size, byteCount))
            if (result.size == limit) throw limitReached
        }
        private val limit = byteCount
    }.buffer()
    try {
        writeTo(sink)
        sink.emit()
    } catch (e: IOException) {
        if (e !== limitReached) throw e
    }
    return result.readByteString()
}

/**
 * 复制一段指定长度的字符串内容
 * @param byteCount 复制的字节长度, 允许超过实际长度, 如果-1则返回完整的字符串内容
 */
fun ResponseBody.peekBytes(byteCount: Long = 1024 * 1024): ByteString {
    val peeked = source().peek()
    return peeked.use {
        if (byteCount < 0) {
            it.readByteString()
        } else {
            it.request(byteCount)
            it.readByteString(minOf(byteCount, it.buffer.size))
        }
    }
}

private object MultipartFields {
    val fileName: Pattern = Pattern.compile(";\\sfilename=\"(.+?)\"")
    val name: Pattern = Pattern.compile(";\\sname=\"(.+?)\"")
}

private fun MultipartBody.Part.field(pattern: Pattern): String? {
    val header = headers?.get("Content-Disposition") ?: return null
    val matcher = pattern.matcher(header)
    return if (matcher.find()) matcher.group(1) else null
}

/**
 * 获取Content-Disposition里面的filename属性值
 * 可以此来判断是否为文件类型
 */
fun MultipartBody.Part.fileName(): String? = field(MultipartFields.fileName)

/**
 * 获取Content-Disposition里面的字段名称
 */
fun MultipartBody.Part.name(): String? = field(MultipartFields.name)

/**
 * 将[MultipartBody.Part.body]作为字符串返回
 * 如果[MultipartBody.Part]有指定fileName那么视为文件类型将返回fileName值而不是文件内容
 */
fun MultipartBody.Part.value(): String? {
    return fileName() ?: body.peekBytes().utf8()
}
