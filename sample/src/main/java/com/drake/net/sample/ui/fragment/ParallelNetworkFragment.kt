package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.Post
import com.drake.net.Trace
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentParallelNetworkBinding

class ParallelNetworkFragment :
    EngineFragment<FragmentParallelNetworkBinding>(R.layout.fragment_parallel_network) {

    override fun initView() {
        bindRequestExample(binding.tvFragment, binding.requestAgain) {

            // 同时发起三个请求
            val deferred = Get<String>(Api.TEXT)
            val deferred1 = Post<String>(Api.TEXT)
            val deferred2 = Trace<String>(Api.TEXT)

            // 同时接收三个请求数据
            val replies = listOf(deferred.await(), deferred1.await(), deferred2.await())
            replies.joinToString("\n\n")
        }
    }

    override fun initData() {
    }

}
