package com.drake.net.result

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class NetStateOperatorsTest {
    private val failure = NetFailure(IllegalStateException("boom"))
    private val states = listOf<NetState<String?>>(
        NetState.Idle, NetState.Loading, NetState.Success("value"),
        NetState.Success(null), NetState.Failure(failure)
    )

    @Test
    fun onlyLoadingIsLoading() {
        assertEquals(listOf(false, true, false, false, false), states.map { it.isLoading })
    }

    @Test
    fun getOrNullReturnsOnlyTheSuccessValue() {
        assertEquals(listOf(null, null, "value", null, null), states.map { it.getOrNull() })
    }

    @Test
    fun mapTransformsSuccessAndKeepsOtherStates() {
        val mapped = states.map { state -> state.map { it?.length ?: -1 } }
        assertSame(NetState.Idle, mapped[0])
        assertSame(NetState.Loading, mapped[1])
        assertEquals(NetState.Success(5), mapped[2])
        assertEquals(NetState.Success(-1), mapped[3])
        assertSame(states[4], mapped[4])
    }

    @Test
    fun foldSelectsExactlyOneBranch() {
        val folded = states.map { state ->
            state.fold({ "idle" }, { "loading" }, { "success:$it" }, { "failure:${it.cause.message}" })
        }
        assertEquals(listOf("idle", "loading", "success:value", "success:null", "failure:boom"), folded)
    }

    @Test
    fun callbacksRunOnlyForTheirStateAndReturnTheReceiver() = runBlocking {
        val calls = mutableListOf<String>()
        states.forEach { state ->
            val returned = state
                .onSuccess { delay(1); calls += "success:$it" }
                .onFailure { delay(1); calls += "failure:${it.cause.message}" }
            assertSame(state, returned)
        }
        assertEquals(listOf("success:value", "success:null", "failure:boom"), calls)
    }

    @Test
    fun transformExceptionsPropagate() {
        val bug = IllegalArgumentException("bug")
        val thrown = assertThrows(IllegalArgumentException::class.java) {
            NetState.Success("value").map<String, Int> { throw bug }
        }
        assertSame(bug, thrown)
    }
}
