package com.drake.net.cache

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ForceCacheTest {
    @Test fun legacyApiNeverStoresOrReplaysAResponse() {
        val cache = ForceCache()
        val request = Request.Builder().url("https://example.test/items").build()
        val response = Response.Builder()
            .protocol(Protocol.HTTP_1_1)
            .request(request)
            .code(200)
            .message("OK")
            .build()
        assertNull(cache.get(request = request))
        assertSame(response, cache.put(response))
        assertNull(cache.get(request = request))
    }
}
