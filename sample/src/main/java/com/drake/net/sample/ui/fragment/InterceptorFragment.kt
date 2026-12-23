package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentInterceptorBinding

class InterceptorFragment :
    EngineFragment<FragmentInterceptorBinding>(R.layout.fragment_interceptor) {

    override fun initView() {
        bindRequestExample(binding.tvFragment, binding.requestAgain) {
            Get<String>(Api.TEXT) {
                // 全局请求头由 GlobalHeaderInterceptor 处理。
            }.await()
        }
    }

    override fun initData() {
    }

}
