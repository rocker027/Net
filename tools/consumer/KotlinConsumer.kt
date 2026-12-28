package example.custom

import com.drake.net.Get
import com.drake.net.Net
import com.drake.net.NetConfig
import com.drake.net.Post
import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.exception.ResponseTooLargeException
import com.drake.net.log.LogRecorder
import com.drake.net.netGet
import com.drake.net.emitNet
import com.drake.net.netPost
import com.drake.net.netResult
import com.drake.net.okhttp.addOriginHeader
import com.drake.net.okhttp.isTrustedOrigin
import com.drake.net.request.await
import com.drake.net.result.NetState
import com.drake.net.result.businessTag
import com.drake.net.result.findCause
import com.drake.net.result.flatMap
import com.drake.net.result.fold
import com.drake.net.result.getOrElse
import com.drake.net.result.getOrNull
import com.drake.net.result.isLoading
import com.drake.net.result.isRetryable
import com.drake.net.result.map
import com.drake.net.result.onFailure
import com.drake.net.result.onSuccess
import com.drake.net.result.recover
import com.drake.net.result.retryAfterMillis
import com.drake.net.result.toKotlinResult
import com.drake.net.result.toNetResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

fun logCompatibility() {
    val id = LogRecorder.generateId()
    LogRecorder.recordRequest(id, "https://example.test", "GET", headers = emptyMap(), body = null)
    LogRecorder.recordResponse(id, 0, 200, headers = emptyMap(), body = null)
    LogRecorder.recordException(id, 0, null, response = null, error = null)
}

/** 只編譯外部呼叫，驗證舊 DSL 和公開 inline 函式可搭配已打包的 AAR。 */
suspend fun CoroutineScope.read(path: String, observe: (NetEvent.Finished) -> Unit) {
    Get<String>(path) { param("page", 1) }.await()
    Post<String>(path) { param("page", 2) }.await()
    NetConfig.diagnostics = NetEventListener { if (it is NetEvent.Finished) observe(it) }
    val request = Net.get(path) { maxResponseBodyBytes = 1024 }
    request.await<Response>().use { it.code }
    request.await<String>(String::class.java)
    try {
        netGet<String>(path) { diagnostics = null }
    } catch (error: ResponseTooLargeException) {
        check(error.limitBytes >= 0)
    }
}

/** 新增的結果、狀態、進度與來源標頭 API，確認打包後的 AAR 可供外部呼叫。 */
suspend fun consumeHelpers(path: String, origin: HttpUrl) {
    val state = MutableStateFlow<NetState<String>>(NetState.Idle)
    val outcome = state.emitNet {
        netPost<String>(path) {
            onUploadProgress { it.progress() }
            onDownloadProgress(intervalMillis = 100) { it.progress() }
        }
    }
    outcome.recover { it.businessTag.toString() }.flatMap { netResult { it.length } }.getOrElse { it.httpCode ?: 0 }
    outcome.toKotlinResult().toNetResult()
    outcome.onFailure {
        if (it.isRetryable) it.retryAfterMillis
        it.findCause<ResponseTooLargeException>()
    }
    state.value.map { it.length }.onSuccess { it.toString() }.onFailure { it.kind }
    state.value.fold({ "" }, { "" }, { it }, { it.kind.name })
    check(!state.value.isLoading || state.value.getOrNull() == null)
    OkHttpClient.Builder().addOriginHeader("Authorization", origin) { it.method }
    origin.isTrustedOrigin(origin)
}
