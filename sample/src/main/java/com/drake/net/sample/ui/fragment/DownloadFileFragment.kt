package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentDownloadFileBinding
import com.drake.net.scope.NetCoroutineScope
import com.drake.net.utils.scopeNetLife
import java.io.File


class DownloadFileFragment :
    EngineFragment<FragmentDownloadFileBinding>(R.layout.fragment_download_file) {

    private lateinit var downloadScope: NetCoroutineScope

    override fun initView() {
        bindMenu(R.menu.menu_download) { item ->
            when (item.itemId) {
                R.id.cancel -> downloadScope.cancel() // 取消下载
                else -> return@bindMenu false
            }
            true
        }
        val listener = viewLifecycleOwner.transferProgress(binding.seek, binding.tvProgress, R.string.progress_download)
        val directory = requireContext().filesDir
        downloadScope = scopeNetLife {
            Get<File>("https://dl.coolapk.com/down?pn=com.coolapk.market&id=NDU5OQ&h=46bb9d98&from=from-web") {
                setDownloadFileName("net.apk")
                setDownloadDir(directory)
                setDownloadMd5Verify()
                setDownloadTempFile()
                addDownloadListener(listener)
            }.await()

            // 下载完成才会执行此处(所有网络请求使用await都会等待请求完成), 只是监听文件下载完成请不要使用[addDownloadListener]
        }
    }

    override fun initData() {
    }
}
