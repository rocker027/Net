package com.drake.net.sample.ui.fragment

import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.drake.net.component.Progress
import com.drake.net.interfaces.ProgressListener
import com.drake.net.sample.R
import kotlinx.coroutines.launch

/** 回呼在 OkHttp 執行緒，更新畫面時跟隨當次視圖與傳輸的生命週期。 */
internal fun LifecycleOwner.transferProgress(
    seek: SeekBar,
    details: TextView,
    @StringRes format: Int,
    status: TextView? = null,
    isCurrent: () -> Boolean = { true }
): ProgressListener {
    val scope = lifecycleScope
    return object : ProgressListener() {
        override fun onProgress(p: Progress) {
            scope.launch {
                if (!isCurrent()) return@launch
                val percent = p.progress()
                seek.progress = percent
                if (!details.isVisible) {
                    details.isVisible = true
                    status?.setText(R.string.transfer_active)
                }
                details.text = if (p.totalByteCount < 0) {
                    details.context.getString(R.string.transfer_unknown_size, p.currentSize(), p.speedSize())
                } else {
                    details.context.getString(
                        format, percent, p.speedSize(), p.totalSize(), p.currentSize(),
                        p.remainSize(), p.useTime(), p.remainTime()
                    )
                }
            }
        }
    }
}
