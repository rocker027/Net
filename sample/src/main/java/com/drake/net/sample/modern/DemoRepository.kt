package com.drake.net.sample.modern

import com.drake.net.netGet
import com.drake.net.sample.constants.Api
import java.util.concurrent.TimeUnit

enum class DemoScenario { SUCCESS, HTTP_ERROR, SLOW, RETRY_SUCCESS, RETRY_AFTER, CALL_TIMEOUT, TOO_LARGE }

/** Repository 只暴露 suspend 资料，不持有 UI、ViewModel 或 UI 状态。 */
fun interface DemoRepository {
    suspend fun load(scenario: DemoScenario): String
}

/** 共用本機示範服務，保留 HTTP 狀態、延遲與取消情境。 */
class LocalDemoRepository : DemoRepository {
    override suspend fun load(scenario: DemoScenario): String =
        netGet("${Api.MODERN}?scenario=${scenario.name}") {
            if (scenario == DemoScenario.CALL_TIMEOUT) {
                setClient { callTimeout(650, TimeUnit.MILLISECONDS) }
            }
            if (scenario == DemoScenario.TOO_LARGE) maxResponseBodyBytes = 4
        }
}
