package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentSwitchDispatcherBinding
import com.drake.net.utils.scopeLife
import com.drake.net.utils.withIO
import com.drake.net.utils.withMain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


class SwitchDispatcherFragment :
    EngineFragment<FragmentSwitchDispatcherBinding>(R.layout.fragment_switch_dispatcher) {

    override fun initView() {
        scopeLife {

            // 点击函数名查看更多相关函数
            val backOnMain = launch(Dispatchers.IO) {
                withMain<String> {
                    "异步调度器切换到主线程"
                }
            }

            withIO<String> {
                "主线程切换到IO调度器"
            }
            backOnMain.join()
            binding.dispatchResult.setText(R.string.dispatch_complete)
        }
    }

    override fun initData() {
    }

}
