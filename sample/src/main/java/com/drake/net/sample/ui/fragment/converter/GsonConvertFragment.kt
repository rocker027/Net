package com.drake.net.sample.ui.fragment.converter

import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.converter.GsonConverter
import com.drake.net.sample.databinding.FragmentCustomConvertBinding
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.ui.fragment.bindRequestExample

class GsonConvertFragment :
    BaseConvertFragment<FragmentCustomConvertBinding>(R.layout.fragment_custom_convert) {

    override fun initView() {
        binding.tvConvertTip.setText(R.string.tip_gson)

        bindRequestExample(binding.tvFragment, binding.requestAgain) {
            Get<GameModel>(Api.GAME) {
                converter = GsonConverter() // 单例转换器, 此时会忽略全局转换器, 在Net中可以直接解析List等嵌套泛型数据
            }.await().list.firstOrNull()?.name ?: getString(R.string.empty_message)
        }
    }

    override fun initData() {
    }

}
