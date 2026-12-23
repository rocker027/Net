package com.drake.net.sample.ui.fragment

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.drake.engine.base.EngineFragment
import com.drake.net.Post
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.contract.AlbumSelectContract
import com.drake.net.sample.databinding.FragmentUploadFileBinding
import com.drake.net.sample.utils.RandomFileUtils
import com.drake.net.utils.TipUtils
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.isActive
import java.io.File

class UploadFileFragment : EngineFragment<FragmentUploadFileBinding>(R.layout.fragment_upload_file) {
    private val albumSelectLauncher = registerForActivityResult(AlbumSelectContract()) { selection ->
        if (selection.code == Activity.RESULT_OK && selection.uri != null) {
            upload(selection.uri)
        } else {
            TipUtils.toast(getString(R.string.selection_cancelled))
        }
    }

    override fun initView() {
        binding.btnFile.setOnClickListener { upload(null) }
        binding.btnUri.setOnClickListener {
            try {
                albumSelectLauncher.launch(null)
            } catch (_: ActivityNotFoundException) {
                binding.transferStatus.setText(R.string.picker_unavailable)
            }
        }
    }

    private fun upload(uri: Uri?) {
        if (!binding.btnFile.isEnabled) return
        binding.btnFile.isEnabled = false
        binding.btnUri.isEnabled = false
        binding.seek.progress = 0
        binding.tvProgress.isVisible = false
        binding.transferStatus.setText(R.string.transfer_start)
        val app = requireContext().applicationContext
        scopeNetLife {
            val listener = viewLifecycleOwner.transferProgress(
                binding.seek, binding.tvProgress, R.string.progress_upload, binding.transferStatus
            ) { isActive }
            Post<String>(Api.UPLOAD) {
                if (uri == null) {
                    // 在请求的 IO 线程生成示例文件。工具也会在复用同大小文件时返回 false。
                    val file = File(app.filesDir, "uploadFile.apk")
                    val unit = RandomFileUtils.FileSizeUnit.MB
                    RandomFileUtils.createRandomFile(file, 30, unit)
                    check(file.isFile && file.length() == unit.getBytes(30))
                    param("file", file)
                } else {
                    param("file", uri)
                }
                addUploadListener(listener)
            }.await()
            binding.seek.progress = 100
            finishUpload(R.string.transfer_upload_done)
        }.catch {
            finishUpload(R.string.upload_failed)
        }
    }

    private fun finishUpload(@StringRes message: Int) {
        binding.transferStatus.setText(message)
        binding.btnFile.isEnabled = true
        binding.btnUri.isEnabled = true
    }

    override fun initData() = Unit
}
