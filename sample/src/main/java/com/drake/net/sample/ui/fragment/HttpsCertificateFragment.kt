package com.drake.net.sample.ui.fragment

import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.okhttp.setSSLCertificate
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentHttpsCertificateBinding
import com.drake.net.utils.scopeNetLife
import kotlinx.coroutines.CoroutineScope

class HttpsCertificateFragment :
    EngineFragment<FragmentHttpsCertificateBinding>(R.layout.fragment_https_certificate) {

    override fun initView() {
        binding.btnTrustCertificate.setOnClickListener {
            runExample(R.string.retry_later) {
                Get<String>("https://github.com/liangjingkanji/Net/").await()
            }
        }
        binding.btnImportCertificate.setOnClickListener {
            runExample(R.string.certificate_hint) {
                Get<String>("https://github.com/liangjingkanji/Net/") {
                    setClient {
                        val privateCertificate = resources.assets.open("https.certificate")
                        setSSLCertificate(privateCertificate)
                    }
                }.await()
            }
        }
    }

    override fun initData() = Unit

    private fun runExample(@StringRes failure: Int, request: suspend CoroutineScope.() -> String) {
        if (!binding.btnTrustCertificate.isEnabled) return
        setBusy(true)
        binding.toggleResponse.isVisible = false
        binding.toggleResponse.setOnClickListener(null)
        binding.tvResponse.setText(R.string.request_in_progress)
        scopeNetLife {
            showResponse(request())
            setBusy(false)
        }.catch {
            binding.tvResponse.setText(failure)
            setBusy(false)
        }
    }

    private fun setBusy(busy: Boolean) {
        binding.btnTrustCertificate.isEnabled = !busy
        binding.btnImportCertificate.isEnabled = !busy
    }

    private fun showResponse(body: String) {
        // GitHub 返回整页 HTML。先排版预览，用户可直接展开，不重复请求。
        val limit = 2048
        if (body.length <= limit) {
            binding.tvResponse.text = body.ifEmpty { getString(R.string.response_empty) }
            return
        }
        val end = if (body[limit - 1].isHighSurrogate()) limit - 1 else limit
        val preview = body.take(end) + "…"
        var expanded = false
        binding.tvResponse.text = preview
        binding.toggleResponse.setText(R.string.show_full_response)
        binding.toggleResponse.isVisible = true
        binding.toggleResponse.setOnClickListener {
            expanded = !expanded
            binding.tvResponse.text = if (expanded) body else preview
            binding.toggleResponse.setText(if (expanded) R.string.show_preview else R.string.show_full_response)
        }
    }
}
