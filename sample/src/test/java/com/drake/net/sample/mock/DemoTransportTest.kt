package com.drake.net.sample.mock

import android.app.Application
import com.drake.net.NetConfig
import com.drake.net.exception.NetErrorKind
import com.drake.net.netResult
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.result.NetResult
import com.drake.net.result.NetState
import com.drake.net.sample.BuildConfig
import com.drake.net.sample.constants.Api
import com.drake.net.sample.modern.DemoScenario
import com.drake.net.sample.modern.LocalDemoRepository
import com.drake.net.sample.modern.toDisplayText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class DemoTransportTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sampleStaysLocalAndKeepsRequestAndResponseBehavior() {
        val builder = OkHttpClient.Builder().toNetOkhttp()
        val network = mutableListOf<String>()
        builder.addNetworkInterceptor { chain ->
            val request = chain.request()
            assertEquals("127.0.0.1", request.url.host)
            assertNull(request.header("token"))
            assertNull(request.header("Authorization"))
            network.add(request.url.encodedPath)
            chain.proceed(request)
        }
        Cache(temp.newFolder(), 1024 * 1024).use { cache ->
            builder.cache(cache)
            builder.installDemoTransport(RuntimeEnvironment.getApplication()).use {
                val client = builder.build()
                fun get(path: String) = Request.Builder().url(Api.HOST + path)
                    .header("Authorization", "synthetic").header("token", "synthetic")
                try {
                    client.newCall(get(Api.TIME).build()).execute().use { response ->
                        assertTrue(response.isSuccessful)
                        assertTrue(response.body?.string().orEmpty().matches(Regex("[0-9-]{10} [0-9:]{8}")))
                    }
                    client.newCall(get(Api.UPLOAD).post("upload".toRequestBody()).build()).execute().use {
                        assertEquals("Upload success", it.body?.string())
                    }
                    client.newCall(get(Api.MODERN + "?scenario=HTTP_ERROR").build()).execute().use {
                        assertEquals(503, it.code)
                    }
                    client.newCall(get(Api.CACHE).build()).execute().use {
                        assertEquals("HTTP cache sample", it.body?.string())
                    }
                    if (BuildConfig.DEBUG) {
                        client.newCall(get(Api.CACHE).cacheControl(CacheControl.FORCE_CACHE).build()).execute().use {
                            assertNotNull(it.cacheResponse)
                            assertEquals("HTTP cache sample", it.body?.string())
                        }
                        assertEquals(listOf(Api.TIME, Api.UPLOAD, Api.MODERN, Api.CACHE), network)
                    } else {
                        assertTrue(network.isEmpty())
                    }
                } finally {
                    client.connectionPool.evictAll()
                }
            }
        }
    }

    @Test fun repositoryResolvesTheLocalScenarioThroughNet() {
        withDemoRepository { repository ->
            assertEquals("本机 API 请求成功", repository.load(DemoScenario.SUCCESS))
        }
    }

    @Test fun sharedDemoCountsRealTerminalEventsWithoutRetainingThePreviousValue() {
        withDemoRepository { repository ->
            repeat(2) {
                assertEquals("10 位读者，1 次请求，本机 API 请求成功", repository.load(DemoScenario.SHARED_GET))
            }
        }
    }

    @Test fun theSizeDemoDistinguishesLocalRejectionFromHttpSuccess() {
        withDemoRepository { repository ->
            val result = netResult { repository.load(DemoScenario.TOO_LARGE) }
            val failure = (result as NetResult.Failure).error
            assertEquals(200, failure.httpCode)
            assertEquals("失败：响应超过 4 字节上限", NetState.Failure(failure).toDisplayText())
            assertEquals("本机 API 请求成功", repository.load(DemoScenario.SUCCESS))
        }
    }

    @Test fun weakNetworkScriptsArePerCallAndDoNotChangeNormalRequests() {
        withDemoRepository { repository ->
            val values = List(2) { async { repository.load(DemoScenario.RETRY_SUCCESS) } }.awaitAll()
            assertEquals(listOf("第 3 次请求成功", "第 3 次请求成功"), values)
            val stopped = netResult { repository.load(DemoScenario.RETRY_AFTER) }
            assertEquals(503, (stopped as NetResult.Failure).error.httpCode)
            val timeout = netResult { repository.load(DemoScenario.CALL_TIMEOUT) }
            assertEquals(NetErrorKind.TIMEOUT, (timeout as NetResult.Failure).error.kind)
            assertEquals("本机 API 请求成功", repository.load(DemoScenario.SUCCESS))
        }
    }

    private fun withDemoRepository(
        test: suspend kotlinx.coroutines.CoroutineScope.(LocalDemoRepository) -> Unit
    ) {
        val previousHost = NetConfig.host
        val previousClient = NetConfig.okHttpClient
        val builder = OkHttpClient.Builder().toNetOkhttp()
        builder.installDemoTransport(RuntimeEnvironment.getApplication()).use {
            val client = builder.build()
            try {
                NetConfig.host = Api.HOST
                NetConfig.okHttpClient = client
                runBlocking { test(LocalDemoRepository()) }
            } finally {
                NetConfig.host = previousHost
                NetConfig.okHttpClient = previousClient
                client.connectionPool.evictAll()
            }
        }
    }
}
