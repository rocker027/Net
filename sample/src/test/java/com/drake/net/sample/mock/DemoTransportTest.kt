package com.drake.net.sample.mock

import android.app.Application
import com.drake.net.NetConfig
import com.drake.net.okhttp.toNetOkhttp
import com.drake.net.sample.BuildConfig
import com.drake.net.sample.constants.Api
import com.drake.net.sample.modern.DemoScenario
import com.drake.net.sample.modern.LocalDemoRepository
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
        val previousHost = NetConfig.host
        val previousClient = NetConfig.okHttpClient
        val builder = OkHttpClient.Builder().toNetOkhttp()
        builder.installDemoTransport(RuntimeEnvironment.getApplication()).use {
            val client = builder.build()
            try {
                NetConfig.host = Api.HOST
                NetConfig.okHttpClient = client
                val repository = LocalDemoRepository()
                assertEquals("本机 API 请求成功", runBlocking { repository.load(DemoScenario.SUCCESS) })
            } finally {
                NetConfig.host = previousHost
                NetConfig.okHttpClient = previousClient
                client.connectionPool.evictAll()
            }
        }
    }
}
