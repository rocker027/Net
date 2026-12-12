package com.drake.net.sample.constants

import com.drake.serialize.serialize.annotation.SerializeConfig
import com.drake.serialize.serialize.serialLazy


/**
 * 本单例类使用 https://github.com/liangjingkanji/Serialize 为字段提供持久化存储
 */
@SerializeConfig(mmapID = "user_config")
object UserConfig {

    @get:Synchronized
    @set:Synchronized
    var token by serialLazy(default = "")

    @get:Synchronized
    @set:Synchronized
    var isLogin by serialLazy(default = false)
}
