package com.drake.net.result

import com.drake.net.exception.NetErrorKind
import com.drake.net.netResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NetResultOperatorsTest {
    private val cause = IOException("offline")
    private val failed: NetResult<String> = NetResult.Failure(NetFailure(cause))
    private val succeeded: NetResult<String> = NetResult.Success("value")

    @Test
    fun getOrElseUsesTheFallbackOnlyForFailure() {
        assertEquals("value", succeeded.getOrElse { error("must not run") })
        assertEquals("offline", failed.getOrElse { it.cause.message.orEmpty() })
        assertNull(NetResult.Success<String?>(null).getOrElse { "fallback" })
        assertEquals(1, failed.getOrElse<Any> { 1 })
    }

    @Test
    fun recoverReplacesOnlyFailure() {
        assertSame(succeeded, succeeded.recover { error("must not run") })
        assertEquals(NetResult.Success("cached"), failed.recover { "cached" })
    }

    @Test
    fun flatMapChainsSuspendingWorkAndShortCircuitsFailure() = runBlocking {
        val chained = succeeded.flatMap { first -> netResult { delay(1); "$first!" } }
        assertEquals(NetResult.Success("value!"), chained)
        assertSame(failed, failed.flatMap<String, Int> { error("must not run") })
    }

    @Test
    fun operatorLambdaExceptionsPropagate() {
        val bug = IllegalArgumentException("bug")
        assertSame(bug, assertThrows(Throwable::class.java) { failed.recover { throw bug } })
        assertSame(bug, assertThrows(Throwable::class.java) { failed.getOrElse { throw bug } })
        assertSame(bug, assertThrows(Throwable::class.java) { succeeded.flatMap<String, Int> { throw bug } })
    }

    @Test
    fun convertsToAndFromKotlinResult() {
        assertEquals(Result.success("value"), succeeded.toKotlinResult())
        assertSame(cause, failed.toKotlinResult().exceptionOrNull())
        assertTrue(NetResult.Success<String?>(null).toKotlinResult().isSuccess)
        assertEquals(succeeded, Result.success("value").toNetResult())
        val converted = Result.failure<String>(cause).toNetResult() as NetResult.Failure
        assertSame(cause, converted.error.cause)
        assertEquals(NetErrorKind.NETWORK, converted.error.kind)
    }

    @Test
    fun toNetResultNeverHidesCancellationOrFatalErrors() {
        val cancellation = CancellationException("cancelled")
        val fatal = AssertionError("fatal")
        val throwable = Throwable("not an exception")
        val fatalWithCause = AssertionError("fatal").apply { initCause(cancellation) }
        val expectations = listOf<Pair<Throwable, Throwable>>(
            cancellation to cancellation,
            IOException(RuntimeException(cancellation)) to cancellation,
            fatal to fatal,
            IOException(RuntimeException(fatal)) to fatal,
            throwable to throwable,
            fatalWithCause to fatalWithCause
        )
        for ((failure, expected) in expectations) {
            val thrown = assertThrows(Throwable::class.java) { Result.failure<Unit>(failure).toNetResult() }
            assertSame(expected, thrown)
        }
    }
}
