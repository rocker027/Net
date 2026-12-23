package com.drake.net.sample.ui.fragment

import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentDownloadFileBinding
import com.drake.net.scope.AndroidScope
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.isActive
import java.io.File

class DownloadFileFragment :
    EngineFragment<FragmentDownloadFileBinding>(R.layout.fragment_download_file) {

    private var downloadScope: AndroidScope? = null

    override fun initView() {
        bindMenu(R.menu.menu_download) { item ->
            if (item.itemId != R.id.cancel) return@bindMenu false
            cancelDownload()
            true
        }
        binding.downloadAction.setOnClickListener {
            if (downloadScope == null) download() else cancelDownload()
        }
        download()
    }

    private fun download() {
        val app = requireContext().applicationContext
        binding.seek.progress = 0
        binding.tvProgress.isVisible = false
        binding.downloadAction.setText(R.string.download_cancel)
        binding.transferStatus.setText(R.string.waiting_download)
        downloadScope = scopeNetLife {
            val listener = viewLifecycleOwner.transferProgress(
                binding.seek, binding.tvProgress, R.string.progress_download, binding.transferStatus
            ) { isActive }
            Get<File>("https://dl.coolapk.com/down?pn=com.coolapk.market&id=NDU5OQ&h=46bb9d98&from=from-web") {
                setDownloadFileName("net.apk")
                setDownloadDir(app.filesDir)
                setDownloadMd5Verify()
                setDownloadTempFile()
                addDownloadListener(listener)
            }.await()

            // 只有 await 成功返回后，文件才已完整保存。
            binding.seek.progress = 100
            finishDownload(R.string.transfer_download_done)
        }.catch {
            if (downloadScope === this) finishDownload(R.string.download_failed)
        }
    }

    private fun cancelDownload() {
        val active = downloadScope ?: return
        active.cancel()
        finishDownload(R.string.transfer_cancelled)
    }

    private fun finishDownload(@StringRes message: Int) {
        downloadScope = null
        binding.transferStatus.setText(message)
        binding.downloadAction.setText(R.string.download_again)
    }

    override fun onDestroyView() {
        downloadScope = null
        super.onDestroyView()
    }

    override fun initData() = Unit
}
