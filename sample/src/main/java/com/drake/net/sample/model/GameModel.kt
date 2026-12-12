package com.drake.net.sample.model

import androidx.annotation.Keep

// Gson、Moshi 與 Fastjson 透過反射建立兩層模型並查找欄位。
@Keep
@kotlinx.serialization.Serializable
data class GameModel(
    var total: Int = 0,
    var list: List<Data> = listOf()
) {

    @Keep
    @kotlinx.serialization.Serializable
    data class Data(
        var id: Int = 0,
        var img: String = "",
        var name: String = "",
        var label: List<String> = listOf(),
        var price: String = "",
        var initialPrice: String = "",
        var grade: Int = 0,
        var discount: Double = 0.0,
        var endTime: Int = 0
    )
}
