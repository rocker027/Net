package com.drake.net.sample.modern

import com.drake.net.netResult
import com.drake.net.result.NetResult
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class SharedGetRepositoryTest {
    private val query = SharedGetRepository.Query("/catalog", "zh-TW", 1)

    @Test fun onlyEquivalentQueriesWithinTheSameRepositoryShareWork() = runTest {
        val ready = CompletableDeferred<Unit>()
        val reads = mutableListOf<SharedGetRepository.Query>()
        fun repository() = SharedGetRepository(this) {
            reads += it
            ready.await()
            it.toString()
        }
        val first = repository()
        val second = repository()
        val a = first.startSession()
        val b = second.startSession()
        val keys = listOf(query, query.copy(endpoint = "/recent"), query.copy(language = "en"), query.copy(page = 2))
        val callers = keys.flatMap { key -> List(2) { async { first.load(a, key.copy()) } } }
        val independent = async { second.load(b, query) }
        runCurrent()
        assertEquals(keys + query, reads)
        assertTrue(runCatching { second.load(a, query) }.exceptionOrNull() is CancellationException)
        ready.complete(Unit)
        assertEquals(keys.flatMap { listOf(it.toString(), it.toString()) }, callers.awaitAll())
        assertEquals(query.toString(), independent.await())
    }

    @Test fun completedAndFailedReadsAreNeverReused() = runTest {
        var count = 0
        val error = IOException("unavailable")
        val repository = SharedGetRepository(this) {
            if (++count == 1) throw error
            count.toString()
        }
        val session = repository.startSession()
        val results = List(2) { async { netResult { repository.load(session, query) } } }.awaitAll()
        assertTrue(results.all { (it as NetResult.Failure).error.cause === error })
        assertEquals("2", repository.load(session, query))
        assertEquals("3", repository.load(session, query))
        assertEquals(3, count)
    }

    @Test fun readersJoiningAndLeavingOnDifferentThreadsShareOneTask() = runBlocking {
        withTimeout(10_000) {
            repeat(20) {
                val calls = AtomicInteger()
                val joined = AtomicInteger()
                val allJoined = CompletableDeferred<Unit>()
                val release = CompletableDeferred<String>()
                val repository = SharedGetRepository(this) {
                    calls.incrementAndGet()
                    release.await()
                }
                val session = repository.startSession()
                val readers = List(10) {
                    async(Dispatchers.Default) {
                        val result = async(start = CoroutineStart.UNDISPATCHED) { repository.load(session, query) }
                        if (joined.incrementAndGet() == 10) allJoined.complete(Unit)
                        result.await()
                    }
                }
                allJoined.await()
                val leaving = readers.take(9)
                leaving.forEach { it.cancel() }
                leaving.joinAll()
                release.complete("kept")
                assertEquals("kept", readers.last().await())
                assertEquals(1, calls.get())
            }
        }
    }

    @Test fun rotatingTheSessionCancelsOldReadsAndRejectsOldTokens() = runTest {
        var count = 0
        val stopped = CompletableDeferred<Unit>()
        val repository = SharedGetRepository(this) {
            if (++count == 1) {
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
            "current"
        }
        val previous = repository.startSession()
        val old = List(2) { async { repository.load(previous, query) } }
        runCurrent()
        val next = repository.startSession()
        runCurrent()
        assertTrue(stopped.isCompleted)
        assertTrue(old.all { it.isCancelled })
        assertTrue(runCatching { repository.load(previous, query) }.exceptionOrNull() is CancellationException)
        assertEquals("current", repository.load(next, query))
        assertEquals(2, count)
    }

    @Test fun aCompletedResultWaitingForDeliveryCannotCrossSessionBoundaries() = runTest {
        val queue = ArrayDeque<Runnable>()
        val paused = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        }
        var count = 0
        val repository = SharedGetRepository(this) { "value-${++count}" }
        val old = repository.startSession()
        val waiting = async(paused, start = CoroutineStart.UNDISPATCHED) { repository.load(old, query) }
        runCurrent()
        assertEquals(1, count)
        assertFalse(waiting.isCompleted)
        val current = repository.startSession()
        while (queue.isNotEmpty()) queue.removeFirst().run()
        assertTrue(waiting.isCancelled)
        assertEquals("value-2", repository.load(current, query))
    }

    @Test fun aLateCompletionCannotRemoveTheReplacementForTheSameKey() = runTest {
        val cleanup = CompletableDeferred<Unit>()
        val response = CompletableDeferred<String>()
        var count = 0
        val repository = SharedGetRepository(this) {
            if (++count == 1) {
                try { awaitCancellation() }
                finally { withContext(NonCancellable) { cleanup.await() } }
            }
            response.await()
        }
        val session = repository.startSession()
        val old = async { repository.load(session, query) }
        runCurrent()
        old.cancelAndJoin()
        val next = async { repository.load(session, query) }
        runCurrent()
        cleanup.complete(Unit)
        runCurrent()
        val additional = async { repository.load(session, query) }
        runCurrent()
        assertEquals(2, count)
        response.complete("replacement")
        assertEquals(listOf("replacement", "replacement"), awaitAll(next, additional))
    }

    @Test fun closingTheOwnerStopsAllQueriesAndBlocksNewWork() = runTest {
        val job = Job(coroutineContext.job)
        val owner = CoroutineScope(coroutineContext + job)
        var count = 0
        val repository = SharedGetRepository(owner) { count++; awaitCancellation() }
        val session = repository.startSession()
        val pending = List(3) { page -> async { repository.load(session, query.copy(page = page)) } }
        runCurrent()
        job.cancelAndJoin()
        pending.joinAll()
        assertTrue(pending.all { it.isCancelled })
        assertTrue(runCatching { repository.load(session, query) }.exceptionOrNull() is CancellationException)
        assertEquals(3, count)
    }
}
