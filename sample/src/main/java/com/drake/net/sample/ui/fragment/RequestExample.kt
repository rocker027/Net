package com.drake.net.sample.ui.fragment

import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.drake.net.result.NetFailure
import com.drake.net.sample.R
import com.drake.net.sample.modern.displayReason
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.CoroutineScope

/** 自动运行一次。出错后可在原地重试，结果只属于当前页面。 */
internal fun Fragment.bindRequestExample(
    output: TextView,
    action: Button,
    request: suspend CoroutineScope.() -> String
) {
    val waiting = output.text
    fun runExample() {
        action.isVisible = false
        output.text = waiting
        scopeNetLife {
            output.text = request().ifEmpty { getString(R.string.response_empty) }
            action.setText(R.string.run_again)
            action.isVisible = true
        }.catch {
            output.text = getString(R.string.failure_detail, NetFailure(it).displayReason())
            action.setText(R.string.try_again)
            action.isVisible = true
        }
    }
    action.setOnClickListener { runExample() }
    runExample()
}
