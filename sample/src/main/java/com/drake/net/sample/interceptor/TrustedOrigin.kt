package com.drake.net.sample.interceptor

import okhttp3.HttpUrl

/** 每一跳均比對完整 HTTPS 來源，包含正規化後的主機與有效埠。 */
internal fun HttpUrl.isTrustedOrigin(origin: HttpUrl): Boolean =
    isHttps && origin.isHttps && host == origin.host && port == origin.port
