package com.drake.net.sample.ui.fragment

import androidx.core.view.isVisible
import com.drake.engine.base.EngineFragment
import com.drake.net.sample.R
import com.drake.net.sample.cache.CacheDemoRepository
import com.drake.net.sample.databinding.FragmentReadCacheBinding
import com.drake.net.utils.scopeNetLife
import okhttp3.CacheControl

/** 先显示标准 HTTP 缓存，再向网络刷新；首次无缓存时直接进入网络请求。 */
class PreviewCacheFragment : EngineFragment<FragmentReadCacheBinding>(R.layout.fragment_read_cache) {

    override fun initView() {
        binding.description.setText(R.string.cache_preview_description)
        binding.requestAgain.setOnClickListener { refresh() }
        refresh()
    }

    private fun refresh() {
        val repository = CacheDemoRepository()
        var cached = false
        binding.requestAgain.isVisible = false
        binding.cacheStatus.isVisible = false
        binding.tvFragment.setText(R.string.reading_cache)
        scopeNetLife {
            binding.tvFragment.text = repository.load(CacheControl.FORCE_NETWORK)
            binding.cacheStatus.setText(R.string.preview_refreshed)
            binding.cacheStatus.isVisible = true
            binding.requestAgain.setText(R.string.run_again)
            binding.requestAgain.isVisible = true
        }.preview(true) {
            // 没有可用缓存时返回 HTTP 504；preview 会跳过预览并继续请求网络。
            binding.tvFragment.text = repository.load(CacheControl.FORCE_CACHE)
            cached = true
            binding.cacheStatus.setText(R.string.preview_cached)
            binding.cacheStatus.isVisible = true
        }.catch {
            if (cached) binding.cacheStatus.setText(R.string.preview_offline)
            else binding.tvFragment.setText(R.string.request_retry)
            binding.requestAgain.setText(R.string.try_again)
            binding.requestAgain.isVisible = true
        }
    }

    override fun initData() = Unit
}
