package com.drake.net.sample.modern

import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.netGet
import com.drake.net.sample.constants.Api
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class DemoScenario {
    SUCCESS, HTTP_ERROR, SLOW, RETRY_SUCCESS, RETRY_AFTER, CALL_TIMEOUT, TOO_LARGE, SHARED_GET
}

/** Repository 只暴露 suspend 资料，不持有 UI、ViewModel 或 UI 状态。 */
fun interface DemoRepository {
    suspend fun load(scenario: DemoScenario): String
}

/** 共用本機示範服務，保留 HTTP 狀態、延遲與取消情境。 */
class LocalDemoRepository : DemoRepository {
    override suspend fun load(scenario: DemoScenario): String {
        if (scenario == DemoScenario.SHARED_GET) return demonstrateSharedGet()
        return netGet("${Api.MODERN}?scenario=${scenario.name}") {
            if (scenario == DemoScenario.CALL_TIMEOUT) {
                setClient { callTimeout(650, TimeUnit.MILLISECONDS) }
            }
            if (scenario == DemoScenario.TOO_LARGE) maxResponseBodyBytes = 4
        }
    }

    /** 同一個畫面動作建立十位讀者。全部加入後才放行，讓本機即時回應也能重現重疊。 */
    private suspend fun demonstrateSharedGet(): String = coroutineScope {
        val ready = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val repository = SharedGetRepository(this) { query ->
            ready.await()
            netGet<String>(query.endpoint) {
                param("scenario", DemoScenario.SHARED_GET.name)
                param("page", query.page)
                setHeader("Accept-Language", query.language)
                diagnostics = NetEventListener { if (it is NetEvent.Finished) calls.incrementAndGet() }
            }
        }
        val session = repository.startSession()
        val query = SharedGetRepository.Query(Api.MODERN, "zh-TW", 1)
        val readers = List(10) {
            async(start = CoroutineStart.UNDISPATCHED) { repository.load(session, query) }
        }
        ready.complete(Unit)
        val results = readers.awaitAll()
        "${results.size} 位读者，${calls.get()} 次请求，${results.first()}"
    }
}
