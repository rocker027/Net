package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentExceptionTraceBinding
import com.drake.net.utils.scopeNetLife


class ExceptionTraceFragment :
    EngineFragment<FragmentExceptionTraceBinding>(R.layout.fragment_exception_trace) {

    override fun initView() {
        scopeNetLife {
            // 本机示例服务返回 404，可在 Logcat 查看全局错误处理器记录的调用位置。
            binding.tvFragment.text = Get<String>("/trace-missing").await()
        }.catch {
            binding.tvFragment.setText(R.string.trace_result)
            handleError(it)
        }
    }

    override fun initData() {
    }

}
