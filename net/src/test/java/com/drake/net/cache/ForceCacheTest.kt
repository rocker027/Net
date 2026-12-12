package com.drake.net.cache

import com.drake.net.request.tagOf
import com.drake.net.tag.NetTag
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ForceCacheTest {
    @Test fun explicitKeysAndMethodFallbackRemainAvailableWithoutEnablingStorage() {
        val request = Request.Builder().url("https://example.test/items?q=1").build()
        assertEquals("GEThttps://example.test/items?q=1", ForceCache.key(request))
        val keyed = request.newBuilder().tagOf(NetTag.CacheKey("fixture")).build()
        assertEquals("fixture", ForceCache.key(keyed))
        assertNull(ForceCache().get(keyed))
    }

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
