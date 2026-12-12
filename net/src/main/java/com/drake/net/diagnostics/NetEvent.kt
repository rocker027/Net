package com.drake.net.diagnostics

import com.drake.net.exception.NetErrorKind
import com.drake.net.request.Method

/** 同步接收診斷。回呼可能來自不同執行緒，請只做非阻塞的記錄或轉送。 */
fun interface NetEventListener {
    fun onEvent(event: NetEvent)
}

/** 僅有數值及封閉的分類。不傳送 URL、標頭、標籤、原始例外或內容。 */
sealed interface NetEvent {
    val id: Long

    data class Started(override val id: Long, val method: Method) : NetEvent

    /** 初次嘗試為 1。之後每次 Net 重試帶上觸發重試的 HTTP 狀態碼。 */
    data class Attempt(override val id: Long, val number: Int, val previousCode: Int?) : NetEvent

    data class Headers(override val id: Long, val code: Int, val source: ResponseSource) : NetEvent

    /** error 為 null 表示已正常交付，原始 Response 由呼叫端繼續讀取。 */
    data class Finished(
        override val id: Long,
        val error: NetErrorKind?,
        val attempts: Int,
        val bodyBytesRead: Long?,
        val timings: NetTimings,
        val responseTooLarge: Boolean = false
    ) : NetEvent
}

enum class ResponseSource { NETWORK, CACHE, REVALIDATED, UNKNOWN }

/** 毫秒。未觀察到的階段為 null。連線包含 TLS，轉換包含讀取內容，各欄不可直接相加。 */
data class NetTimings(
    val totalMillis: Long,
    val dnsMillis: Long?,
    val connectMillis: Long?,
    val tlsMillis: Long?,
    val waitForHeadersMillis: Long?,
    val conversionMillis: Long?
)
