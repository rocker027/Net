package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentSuperIntervalBinding
import com.drake.net.time.Interval
import com.drake.net.time.IntervalStatus
import java.util.concurrent.TimeUnit

class SuperIntervalFragment :
    EngineFragment<FragmentSuperIntervalBinding>(R.layout.fragment_super_interval) {

    private lateinit var interval: Interval

    override fun initView() {
        interval = Interval(0, 1, TimeUnit.SECONDS, 10).life(viewLifecycleOwner)
        interval.subscribe {
            binding.tvFragment.text = it.toString()
        }.finish {
            binding.tvFragment.setText(R.string.timer_finished)
            updateAction()
        }.start()

        bindMenu(R.menu.menu_interval) { item -> control(item.itemId) }
        binding.toggleTimer.setOnClickListener {
            control(when (interval.state) {
                IntervalStatus.STATE_ACTIVE -> R.id.pause
                IntervalStatus.STATE_PAUSE -> R.id.resume
                IntervalStatus.STATE_IDLE -> R.id.start
            })
        }
        binding.resetTimer.setOnClickListener { control(R.id.reset) }
    }

    private fun control(action: Int): Boolean {
        when (action) {
            R.id.start -> interval.start()
            R.id.pause -> interval.pause()
            R.id.resume -> interval.resume()
            R.id.reset -> {
                interval.reset()
                binding.tvFragment.text = interval.count.toString()
            }
            R.id.switch_interval -> interval.switch()
            R.id.stop -> interval.stop()
            R.id.cancel -> {
                interval.cancel()
                binding.tvFragment.setText(R.string.timer_cancelled)
            }
            else -> return false
        }
        updateAction()
        return true
    }

    private fun updateAction() {
        val label = when (interval.state) {
            IntervalStatus.STATE_ACTIVE -> R.string.interval_pause
            IntervalStatus.STATE_PAUSE -> R.string.interval_resume
            IntervalStatus.STATE_IDLE -> R.string.interval_start
        }
        binding.toggleTimer.setText(label)
    }

    override fun initData() = Unit
}
