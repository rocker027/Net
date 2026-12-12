package com.drake.net.sample.ui.fragment

import android.view.View
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentTimingRequestBinding
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay

class TimingRequestFragment : EngineFragment<FragmentTimingRequestBinding>(R.layout.fragment_timing_request) {

    private var scope: CoroutineScope? = null

    override fun initView() {
        binding.v = this
    }

    override fun initData() {
    }

    override fun onClick(v: View) {
        when (v) {
            binding.btnRepeat -> repeatRequest()
            binding.infinityRepeat -> infinityRequest()
            binding.btnCancel -> scope?.cancel()
        }
    }

    private fun repeatRequest() = poll(10)

    private fun infinityRequest() = poll(null)

    private fun poll(limit: Int?) {
        scope?.cancel()
        scope = scopeNetLife {
            var count = 0
            while (limit == null || count < limit) {
                delay(1_000)
                binding.tvContent.text = Get<String>(Api.TIME).await()
                count++
            }
        }
    }
}
