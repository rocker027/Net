package com.drake.net.sample.ui.fragment

import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.drake.engine.base.EngineFragment
import com.drake.net.Post
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentAutoDialogBinding
import com.drake.net.utils.scopeDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AutoDialogFragment :
    EngineFragment<FragmentAutoDialogBinding>(R.layout.fragment_auto_dialog) {

    override fun initView() {
        binding.requestAgain.setOnClickListener { request() }
        request()
    }

    private fun request() {
        val screen = viewLifecycleOwner.lifecycleScope
        binding.requestAgain.isVisible = false
        binding.tvFragment.setText(R.string.waiting_data)
        scopeDialog {
            binding.tvFragment.text = Post<String>(Api.DELAY) {
                param("username", "你的账号")
                param("password", "123456")
            }.await()
        }.catch {
            binding.tvFragment.setText(R.string.request_retry)
        }.finally { failure ->
            screen.launch {
                if (failure is CancellationException) binding.tvFragment.setText(R.string.cancelled)
                binding.requestAgain.setText(if (failure == null) R.string.run_again else R.string.try_again)
                binding.requestAgain.isVisible = true
            }
        }
    }

    override fun initData() = Unit
}
