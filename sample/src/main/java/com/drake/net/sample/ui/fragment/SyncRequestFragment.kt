package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Net
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.databinding.FragmentSyncRequestBinding
import com.drake.net.utils.scopeLife
import com.drake.net.utils.withIO
import kotlinx.coroutines.CancellationException

class SyncRequestFragment :
    EngineFragment<FragmentSyncRequestBinding>(R.layout.fragment_sync_request) {

    override fun initView() {
        scopeLife {
            val result = try {
                withIO { Net.post(Api.TEXT).execute<String>() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                getString(R.string.sync_error, e.message)
            }
            // 页面销毁时，作用域会取消，避免继续更新旧视图。
            binding.tvFragment.text = result
        }
    }

    override fun initData() {
    }
}
