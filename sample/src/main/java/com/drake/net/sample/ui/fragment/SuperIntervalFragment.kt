package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentSuperIntervalBinding
import com.drake.net.time.Interval
import java.util.concurrent.TimeUnit


class SuperIntervalFragment :
    EngineFragment<FragmentSuperIntervalBinding>(R.layout.fragment_super_interval) {

    private lateinit var interval: Interval // 轮询器

    override fun initView() {
        bindMenu(R.menu.menu_interval) { item ->
            when (item.itemId) {
                R.id.start -> interval.start()
                R.id.pause -> interval.pause()
                R.id.resume -> interval.resume()
                R.id.reset -> interval.reset()
                R.id.switch_interval -> interval.switch()
                R.id.stop -> interval.stop()
                R.id.cancel -> interval.cancel()
                else -> return@bindMenu false
            }
            true
        }
        // 自定义计数器个数的轮询器, 当[start]]比[end]值大, 且end不等于-1时, 即为倒计时
        interval = Interval(0, 1, TimeUnit.SECONDS, 10).life(viewLifecycleOwner)
        // interval = Interval(1, TimeUnit.SECONDS) // 每秒回调一次, 不会自动结束
        interval.subscribe {
            binding.tvFragment.text = it.toString()
        }.finish {
            binding.tvFragment.setText(R.string.timer_finished)
        }.start()
    }

    override fun initData() {
    }
}
