package com.drake.net.sample.constants


/*
建议请求路径都写在一个单例类中, 方便查找和替换
*/
object Api {
    // 專供示範用的保留網域，兩種變體都在本機處理。
    const val HOST = "https://demo.invalid"
    const val MODERN = "/demo"

    const val TEXT = "/text"
    const val CACHE = "/cache"
    const val DELAY = "/delay"
    const val UPLOAD = "/upload"
    const val GAME = "/game"
    const val DATA = "/data"
    const val ARRAY = "/array"
    const val CONFIG = "/config"
    const val USER_INFO = "/userInfo"
    const val TIME = "/time"
    const val Token = "/token"
}
