package com.drake.net.sample.ui.fragment

import android.view.View
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentTimingRequestBinding
import com.drake.net.scope.AndroidScope
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay

class TimingRequestFragment : EngineFragment<FragmentTimingRequestBinding>(R.layout.fragment_timing_request) {

    private var scope: AndroidScope? = null

    override fun initView() {
        binding.v = this
    }

    override fun initData() {
    }

    override fun onClick(v: View) {
        when (v) {
            binding.btnRepeat -> repeatRequest()
            binding.infinityRepeat -> infinityRequest()
            binding.btnCancel -> {
                scope?.cancel()
                scope = null
                binding.btnCancel.isEnabled = false
                binding.tvContent.setText(R.string.poll_cancelled)
            }
        }
    }

    override fun onDestroyView() {
        scope = null
        super.onDestroyView()
    }

    private fun repeatRequest() = poll(10)

    private fun infinityRequest() = poll(null)

    private fun poll(limit: Int?) {
        scope?.cancel()
        binding.btnCancel.isEnabled = true
        binding.tvContent.setText(R.string.request_in_progress)
        scope = scopeNetLife(dispatcher = Dispatchers.Main.immediate) {
            var count = 0
            while (limit == null || count < limit) {
                delay(1_000)
                val time = Get<String>(Api.TIME).await()
                count++
                val label = if (count == limit) R.string.poll_done else R.string.poll_count
                binding.tvContent.text = getString(label, count, time)
            }
            binding.btnCancel.isEnabled = false
            scope = null
        }.catch {
            if (scope !== this) return@catch
            scope = null
            binding.btnCancel.isEnabled = false
            binding.tvContent.setText(R.string.request_retry)
        }
    }
}
