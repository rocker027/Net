/*
 * MIT License
 *
 * Copyright (c) 2026 rocker027 (maintenance fork)
 */

package com.drake.net.request

import com.drake.net.internal.NetCall
import com.drake.net.response.closeOnConversionFailure
import com.drake.net.response.convert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Response
import java.lang.reflect.Type
import kotlin.reflect.typeOf

/**
 * 在 IO dispatcher 執行已設定的請求，適合從主執行緒直接呼叫。
 * 請求建立與設定發生在呼叫本方法之前；若也需要切換這些工作，請使用 [com.drake.net.netGet] 等入口。
 */
suspend inline fun <reified T> BaseRequest.await(): T =
    awaitOnIo({ it.convert<T>() }) { NetCall(this@await, typeOf<T>()) }

/** 使用明確的 [type] 保留巢狀泛型，並在 IO dispatcher 執行請求。 */
suspend fun <T> BaseRequest.await(type: Type): T =
    awaitOnIo({ it.convert<T>(type) }) { NetCall(this@await) }

/** IO 完成後仍可能在切回呼叫端時取消。交付成功前，原始回應由此處持有。 */
@PublishedApi
internal suspend fun <T> awaitOnIo(convert: (Response) -> T, prepare: CoroutineScope.() -> NetCall): T {
    var pending: Response? = null
    var operation: NetCall? = null
    try {
        val value = withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            val call = prepare()
            operation = call
            call.awaitForDelivery(convert).also { pending = it as? Response }
        }
        operation?.finish()
        return value
    } catch (failure: Throwable) {
        pending?.closeOnConversionFailure(failure)
        operation?.finish(failure)
        throw failure
    }
}
