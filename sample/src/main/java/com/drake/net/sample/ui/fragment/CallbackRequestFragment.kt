package com.drake.net.sample.ui.fragment

import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.drake.engine.base.EngineFragment
import com.drake.net.Net
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentCallbackRequestBinding
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException

class CallbackRequestFragment :
    EngineFragment<FragmentCallbackRequestBinding>(R.layout.fragment_callback_request) {

    private var call: Call? = null

    override fun initData() = Unit

    override fun initView() {
        binding.requestAgain.setOnClickListener { request() }
        request()
    }

    private fun request() {
        if (call != null) return
        binding.tvFragment.setText(R.string.waiting_result)
        binding.requestAgain.isVisible = false
        val screen = viewLifecycleOwner.lifecycleScope
        fun display(body: String?) {
            screen.launch {
                call = null
                binding.tvFragment.text = when {
                    body == null -> getString(R.string.request_retry)
                    body.isEmpty() -> getString(R.string.response_empty)
                    else -> body
                }
                binding.requestAgain.setText(if (body == null) R.string.try_again else R.string.run_again)
                binding.requestAgain.isVisible = true
            }
        }
        // Net 同样支持 OkHttp 原始的队列任务，回调在子线程执行。
        call = Net.post(Api.TEXT).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = display(null)

            override fun onResponse(call: Call, response: Response) {
                val body = try {
                    response.use { if (it.isSuccessful) it.body?.string() else null }
                } catch (_: IOException) {
                    null
                }
                display(body)
            }
        })
    }

    override fun onDestroyView() {
        call?.cancel()
        call = null
        super.onDestroyView()
    }
}
