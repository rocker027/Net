package com.drake.net.sample.modern

import com.drake.net.netResult
import com.drake.net.result.NetResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 僅合併本機示例中尚未完成、資料等價的 GET。共享的是已解析的字串。
 * owner 的生命週期由使用端管理，獨立於任何單一等候者。
 */
internal class SharedGetRepository(
    private val owner: CoroutineScope,
    private val get: suspend (Query) -> String
) {
    data class Query(val endpoint: String, val language: String, val page: Int)

    /** 只在記憶體比較物件身分，不含帳號或憑證，也不隨請求送出。 */
    class Session

    private class Entry(val task: Deferred<NetResult<String>>, var readers: Int = 0)

    private val ownerJob = requireNotNull(owner.coroutineContext[Job])
    private val lock = Any()
    private val pending = mutableMapOf<Query, Entry>()
    private var active: Session? = null

    /** 每次登入、登出或切換權限時輪替，即使稍後切回同一帳號也不沿用舊工作。 */
    fun startSession(): Session {
        val session = Session()
        val previous = synchronized(lock) {
            active = session
            pending.values.toList().also { pending.clear() }
        }
        previous.forEach { it.task.cancel() }
        return session
    }

    suspend fun load(session: Session, query: Query): String {
        currentCoroutineContext().ensureActive()
        val entry = synchronized(lock) {
            checkSession(session)
            val existing = pending[query]?.takeUnless { it.task.isCompleted || it.task.isCancelled }
            (existing ?: create(query)).also { it.readers++ }
        }
        try {
            val result = entry.task.await()
            currentCoroutineContext().ensureActive()
            // 成功完成後，等候者仍可能排隊等待切回自己的 dispatcher。
            synchronized(lock) { checkSession(session) }
            return result.getOrThrow()
        } finally {
            val last = synchronized(lock) {
                entry.readers--
                if (entry.readers == 0) removeIfCurrent(query, entry)
                entry.readers == 0
            }
            if (last) entry.task.cancel()
        }
    }

    /** 持鎖時只建立 lazy 工作。離開鎖後才由 await 啟動網路。 */
    private fun create(query: Query): Entry {
        val entry = Entry(owner.async(start = CoroutineStart.LAZY) { netResult { get(query) } })
        pending[query] = entry
        entry.task.invokeOnCompletion {
            synchronized(lock) { removeIfCurrent(query, entry) }
        }
        return entry
    }

    private fun removeIfCurrent(query: Query, entry: Entry) {
        if (pending[query] === entry) pending.remove(query)
    }

    private fun checkSession(session: Session) {
        ownerJob.ensureActive()
        if (session !== active) throw CancellationException("Session has changed")
    }
}
