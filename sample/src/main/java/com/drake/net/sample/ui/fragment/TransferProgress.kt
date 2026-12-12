package com.drake.net.sample.ui.fragment

import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.drake.net.component.Progress
import com.drake.net.interfaces.ProgressListener
import kotlinx.coroutines.launch

/** 回呼在 OkHttp 執行緒，更新畫面時跟隨當次視圖的生命週期。 */
internal fun LifecycleOwner.transferProgress(
    seek: SeekBar,
    details: TextView,
    @StringRes format: Int
): ProgressListener {
    val scope = lifecycleScope
    return object : ProgressListener() {
        override fun onProgress(p: Progress) {
            scope.launch {
                val percent = p.progress()
                seek.progress = percent
                details.text = details.context.getString(
                    format, percent, p.speedSize(), p.totalSize(), p.currentSize(),
                    p.remainSize(), p.useTime(), p.remainTime()
                )
            }
        }
    }
}
