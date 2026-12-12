/*
 * MIT License
 *
 * Copyright (c) 2023 劉強東 https://github.com/liangjingkanji
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package com.drake.net.scope

import android.app.Dialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import com.drake.net.NetConfig
import com.drake.net.utils.runMain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private val nextLaunchId = AtomicLong()

// 僅在主執行緒存取。關窗後仍保留序號，拒絕晚到的顯示請求；弱鍵不留住 Dialog。
private val lastShown = WeakHashMap<Dialog, Long>()

/**
 * 自动加载对话框网络请求
 *
 *
 * 开始: 显示对话框
 * 错误: 提示错误信息, 关闭对话框
 * 完全: 关闭对话框
 *
 * Activity 销毁时取消作用域内所有协程（含 kotlinx launch 的子协程）并同步关闭对话框。
 * 生命周期观察者只弱引用作用域，结束后不会被 Activity 留住。
 *
 * @param activity 对话框跟随生命周期的FragmentActivity
 * @param dialog 不使用默认的加载对话框而指定对话框
 * @param cancelable 是否允许用户取消对话框
 */
@Suppress("DEPRECATION")
class DialogCoroutineScope(
    val activity: FragmentActivity,
    var dialog: Dialog? = null,
    val cancelable: Boolean? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Main
) : NetCoroutineScope(activity, Lifecycle.Event.ON_DESTROY, dispatcher), LifecycleObserver {

    // 只計算會顯示對話框的 launch；直接使用 kotlinx.launch 的子協程不負責視窗。
    private val launches = AtomicInteger()
    @Volatile
    private var launchId = 0L
    private var shownId = 0L
    private var shownDialog: Dialog? = null

    override fun launch(block: suspend CoroutineScope.() -> Unit): NetCoroutineScope {
        launchId = nextLaunchId.incrementAndGet()
        launches.incrementAndGet()
        return super.launch(block)
    }

    override fun start() {
        val id = launchId
        runMain {
            if (launches.get() == 0 || coroutineContext[Job]?.isActive != true ||
                activity.isDestroyed || activity.isFinishing
            ) return@runMain

            val current = dialog ?: NetConfig.dialogFactory.onCreate(activity)
            if ((lastShown[current] ?: 0L) > id) return@runMain
            if (shownDialog !== current) releaseDialog()
            dialog = current
            cancelable?.let { current.setCancelable(it) }
            current.setOnCancelListener { cancel() }
            lastShown[current] = id
            shownId = id
            shownDialog = current
            current.show()
        }
    }

    /** 同一個 Dialog 交給別的作用域後，舊工作不可再清除監聽器或關閉視窗。 */
    private fun releaseDialog() {
        val current = shownDialog ?: return
        shownDialog = null
        if (lastShown[current] != shownId) return
        current.setOnCancelListener(null)
        current.dismiss()
    }

    override fun previewFinish(succeed: Boolean) {
        super.previewFinish(succeed)
        val id = launchId
        if (succeed && previewBreakLoading && launches.get() == 1) {
            runMain {
                // 預覽回呼排隊期間，另一個 launch 可能已接手。
                if (shownId == id && launches.get() == 1) releaseDialog()
            }
        }
    }

    override fun cancel(cause: CancellationException?) {
        try {
            // Activity 銷毀時必須在 onDestroy 內同步關窗，不能等子協程完成。
            runMain { releaseDialog() }
        } finally {
            super.cancel(cause)
        }
    }

    override fun finally(e: Throwable?) {
        try {
            super.finally(e)
        } finally {
            if (launches.decrementAndGet() == 0) {
                // 投遞期間可能有新的 launch，執行時再確認一次。
                runMain { if (launches.get() == 0) releaseDialog() }
            }
        }
    }
}
