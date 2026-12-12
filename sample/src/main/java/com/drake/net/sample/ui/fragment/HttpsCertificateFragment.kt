package com.drake.net.sample.ui.fragment

import com.drake.engine.base.EngineFragment
import com.drake.net.Get
import com.drake.net.okhttp.setSSLCertificate
import com.drake.net.sample.R
import com.drake.net.sample.databinding.FragmentHttpsCertificateBinding
import com.drake.net.utils.scopeNetLife

class HttpsCertificateFragment :
    EngineFragment<FragmentHttpsCertificateBinding>(R.layout.fragment_https_certificate) {

    override fun initView() {
        binding.btnTrustCertificate.setOnClickListener { useSystemTrust() }
        binding.btnImportCertificate.setOnClickListener { importCertificate() }
    }

    override fun initData() {
    }

    private fun useSystemTrust() {
        scopeNetLife {
            binding.tvResponse.text = Get<String>("https://github.com/liangjingkanji/Net/").await()
        }
    }

    /**
     * 导入私有证书
     */
    private fun importCertificate() {
        scopeNetLife {
            binding.tvResponse.text = Get<String>("https://github.com/liangjingkanji/Net/") {
                setClient {
                    val privateCertificate = resources.assets.open("https.certificate")
                    setSSLCertificate(privateCertificate)
                }
            }.await()
        }.catch {
            binding.tvResponse.text = "请先在 assets 提供与目标站点匹配的 https.certificate，并检查证书及连接"
        }
    }

}
