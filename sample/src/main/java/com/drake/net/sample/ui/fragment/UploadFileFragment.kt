package com.drake.net.sample.ui.fragment

import android.app.Activity
import android.net.Uri
import com.drake.engine.base.EngineFragment
import com.drake.net.Post
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.contract.AlbumSelectContract
import com.drake.net.sample.databinding.FragmentUploadFileBinding
import com.drake.net.sample.utils.RandomFileUtils
import com.drake.net.utils.TipUtils
import com.drake.net.utils.scopeNetLife
import java.io.File


class UploadFileFragment : EngineFragment<FragmentUploadFileBinding>(R.layout.fragment_upload_file) {
    private val albumSelectLauncher = registerForActivityResult(AlbumSelectContract()) {
        when (it.code) {
            Activity.RESULT_CANCELED -> TipUtils.toast(getString(R.string.selection_cancelled))
            Activity.RESULT_OK -> uploadUri(it.uri)
        }
    }

    override fun initView() {
        binding.btnFile.setOnClickListener {
            uploadFile()
        }
        binding.btnUri.setOnClickListener {
            albumSelectLauncher.launch(null)
        }
    }

    private fun uploadFile() {
        val listener = viewLifecycleOwner.transferProgress(binding.seek, binding.tvProgress, R.string.progress_upload)
        scopeNetLife {
            Post<String>(Api.UPLOAD) {
                param("file", getRandomFile())
                addUploadListener(listener)
            }.await()
        }
    }

    private fun uploadUri(uri: Uri?) {
        val listener = viewLifecycleOwner.transferProgress(binding.seek, binding.tvProgress, R.string.progress_upload)
        scopeNetLife {
            Post<String>(Api.UPLOAD) {
                param("file", uri)
                addUploadListener(listener)
            }.await()
        }
    }

    /** 生成指定大小的随机文件 */
    private fun getRandomFile(): File {
        val file = File(requireContext().filesDir, "uploadFile.apk")
        // 本演示项目的Mock服务不支持太大的文件, 可能会OOM溢出, 实际接口请求不存在
        RandomFileUtils.createRandomFile(file, 30, RandomFileUtils.FileSizeUnit.MB)
        return file
    }

    override fun initData() {
    }
}
