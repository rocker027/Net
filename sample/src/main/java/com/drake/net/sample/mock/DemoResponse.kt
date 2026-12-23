package com.drake.net.sample.mock

import android.content.Context
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.interceptor.isTrustedOrigin
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.modern.DemoScenario
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class DemoResponse(
    val text: String,
    val status: Int = 200,
    val type: String = "text/plain",
    val delayMillis: Long = 0,
    val cacheControl: String = "no-store",
    val headersDelayMillis: Long = 0,
    val retryAfter: String? = null
)

private val demoOrigin = Api.HOST.toHttpUrl()

internal fun HttpUrl.isDemo() = isTrustedOrigin(demoOrigin)

internal fun Context.demoResponse(url: HttpUrl, method: String): DemoResponse {
    fun json(id: Int) = DemoResponse(
        resources.openRawResource(id).bufferedReader().use { it.readText() },
        type = "application/json; charset=utf-8", delayMillis = 500
    )
    return when (url.encodedPath) {
        Api.TEXT -> DemoResponse("Request Success : $method")
        Api.CACHE -> DemoResponse("HTTP cache sample", cacheControl = "public, max-age=60")
        Api.DELAY -> DemoResponse("Request Success : $method", delayMillis = 2_000)
        Api.UPLOAD -> DemoResponse("Upload success")
        Api.GAME -> json(R.raw.game).pageOfGames(url)
        Api.DATA -> json(R.raw.data)
        Api.ARRAY -> json(R.raw.array)
        Api.USER_INFO -> json(R.raw.user)
        Api.CONFIG -> json(R.raw.config)
        Api.TIME -> DemoResponse(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()), delayMillis = 1_000)
        Api.MODERN -> modernResponse(url)
        else -> DemoResponse("Not found", status = 404)
    }
}

private const val PAGE_SIZE = 5

/** 只有分页示例传入页码。转换器示例仍收到未经改写的原始 JSON。 */
private fun DemoResponse.pageOfGames(url: HttpUrl): DemoResponse {
    val page = url.queryParameter("page")?.toIntOrNull()?.coerceAtLeast(1) ?: return this
    val query = url.queryParameter("search").orEmpty().trim()
    val games = Json.decodeFromString<GameModel>(text).list
    val matches = if (query.isEmpty()) games else games.filter { it.name.contains(query, ignoreCase = true) }
    val from = ((page - 1L) * PAGE_SIZE).coerceAtMost(matches.size.toLong()).toInt()
    val items = matches.subList(from, minOf(from + PAGE_SIZE, matches.size))
    return copy(text = Json.encodeToString(GameModel(matches.size, items)))
}

private fun modernResponse(url: HttpUrl): DemoResponse {
    val attempt = url.queryParameter("attempt")?.toIntOrNull() ?: 1
    val busy = DemoResponse("本机 API 请求失败", status = 503)
    return when (url.queryParameter("scenario")) {
        DemoScenario.HTTP_ERROR.name -> busy
        DemoScenario.SLOW.name -> DemoResponse("慢请求结果", delayMillis = 2_000)
        DemoScenario.RETRY_SUCCESS.name -> if (attempt <= 2) busy.copy(headersDelayMillis = 120)
            else DemoResponse("第 ${attempt} 次请求成功")
        DemoScenario.RETRY_AFTER.name -> if (attempt == 1) busy.copy(retryAfter = "2")
            else DemoResponse("意外重试")
        DemoScenario.CALL_TIMEOUT.name -> busy.copy(headersDelayMillis = if (attempt == 1) 200 else 600)
        DemoScenario.TOO_LARGE.name -> DemoResponse("12345")
        else -> DemoResponse("本机 API 请求成功")
    }
}
