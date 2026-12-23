package com.drake.net.sample.ui.fragment.converter

import com.drake.net.Get
import com.drake.net.sample.R
import com.drake.net.sample.constants.Api
import com.drake.net.sample.converter.SerializationConverter
import com.drake.net.sample.databinding.FragmentCustomConvertBinding
import com.drake.net.sample.model.GameModel
import com.drake.net.sample.ui.fragment.bindRequestExample

class SerializationConvertFragment :
    BaseConvertFragment<FragmentCustomConvertBinding>(R.layout.fragment_custom_convert) {

    override fun initView() {
        binding.tvConvertTip.setText(R.string.tip_serialization)

        bindRequestExample(binding.tvFragment, binding.requestAgain) {
            val data = Get<GameModel>(Api.GAME) {
                // 该转换器直接解析JSON中的data字段, 而非返回的整个JSON字符串
                converter = SerializationConverter() // 单例转换器, 此时会忽略全局转换器
            }.await()

            data.list.firstOrNull()?.name ?: getString(R.string.empty_message)
        }
    }

    override fun initData() {
    }

}
