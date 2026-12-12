package com.drake.net.sample.converter

import com.alibaba.fastjson2.JSON
import com.alibaba.fastjson2.JSONReader
import com.drake.net.convert.JSONConvert
import org.json.JSONObject
import java.lang.reflect.Type

class FastJsonConverter : JSONConvert(code = "errorCode", message = "errorMsg", success = "0") {

    override fun <R> String.parseBody(succeed: Type): R? {
        val string = try {
            JSONObject(this).getString("data")
        } catch (e: Exception) {
            this
        }
        // 先執行無參數建構子保留預設值，再依欄位名稱填入資料。
        return JSON.parseObject(
            string, succeed,
            JSONReader.Feature.FieldBased, JSONReader.Feature.UseDefaultConstructorAsPossible
        )
    }
}
