package com.drake.net.result

import com.drake.net.emitNet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class EmitNetTest {
    private val state = MutableStateFlow<NetState<String>>(NetState.Idle)

    @Test
    fun writesLoadingThenSuccessAndReturnsTheResult() = runBlocking {
        var during: NetState<String>? = null
        val outcome = state.emitNet { during = state.value; "value" }
        assertSame(NetState.Loading, during)
        assertEquals(NetState.Success("value"), state.value)
        assertEquals(NetResult.Success("value"), outcome)
    }

    @Test
    fun writesFailureWithoutThrowing() = runBlocking {
        val cause = IOException("offline")
        val outcome = state.emitNet { throw cause } as NetResult.Failure
        assertSame(cause, outcome.error.cause)
        assertEquals(NetState.Failure(outcome.error), state.value)
    }

    @Test
    fun cancellationWritesNoTerminalState() {
        val cancellation = CancellationException("cancelled")
        val thrown = assertThrows(CancellationException::class.java) {
            runBlocking { state.emitNet { throw cancellation } }
        }
        assertEquals("cancelled", thrown.message)
        assertSame(NetState.Loading, state.value)
    }

    @Test
    fun timeoutInsideTheBlockLeavesLoadingForTheCaller() {
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking { state.emitNet { withTimeout(1) { delay(60_000); "late" } } }
        }
        assertSame(NetState.Loading, state.value)
    }

    @Test
    fun alreadyCancelledCallerWritesNothing() = runBlocking {
        var executed = false
        launch {
            cancel()
            state.emitNet { executed = true; "value" }
        }.join()
        assertSame(NetState.Idle, state.value)
        assertEquals(false, executed)
    }

    @Test
    fun cancelledOlderCallNeverOverwritesTheNewerState() = runBlocking {
        lateinit var release: Continuation<String>
        val older = launch(start = CoroutineStart.UNDISPATCHED) {
            state.emitNet { suspendCoroutine { release = it } }
        }
        older.cancel()
        state.emitNet { "newer" }
        release.resume("older")
        older.join()
        assertEquals(NetState.Success("newer"), state.value)
    }

    @Test
    fun fatalErrorsPropagate() {
        val fatal = AssertionError("fatal")
        val thrown = assertThrows(AssertionError::class.java) {
            runBlocking { state.emitNet { throw fatal } }
        }
        assertEquals("fatal", thrown.message)
        assertSame(NetState.Loading, state.value)
    }
}
