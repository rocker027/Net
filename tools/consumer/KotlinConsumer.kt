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
import com.drake.net.request.await
import kotlinx.coroutines.CoroutineScope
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
