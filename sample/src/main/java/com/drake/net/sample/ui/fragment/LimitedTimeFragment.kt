package com.drake.net.sample.ui.fragment

import android.view.View
import androidx.lifecycle.lifecycleScope
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentLimitedTimeBinding
import com.drake.net.utils.scopeDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class LimitedTimeFragment : EngineFragment<FragmentLimitedTimeBinding>(R.layout.fragment_limited_time) {
    override fun initView() {
        binding.v = this
    }

    override fun initData() = Unit

    override fun onClick(v: View) {
        if (!v.isEnabled) return
        v.isEnabled = false
        val screen = viewLifecycleOwner.lifecycleScope
        binding.tvResult.setText(R.string.request_in_progress)
        scopeDialog {
            binding.tvResult.text = withTimeout(100) {
                Get<String>(Api.TEXT).await()
            }
        }.catch {
            binding.tvResult.setText(R.string.request_retry)
        }.finally { failure ->
            // 超时属于取消，不会经过 catch。关闭页面后不再更新旧视图。
            screen.launch {
                if (failure is CancellationException) {
                    binding.tvResult.setText(
                        if (failure is TimeoutCancellationException) R.string.limit_elapsed else R.string.cancelled
                    )
                }
                v.isEnabled = true
            }
        }
    }
}
