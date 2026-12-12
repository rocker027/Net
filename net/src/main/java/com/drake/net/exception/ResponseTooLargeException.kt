package com.drake.net.exception

import okhttp3.Response

/** 內建轉換器拒絕過大的內容。不能交由捕捉 ConvertException 的後備解析器再次讀取。 */
class ResponseTooLargeException(response: Response, val limitBytes: Long) :
    HttpResponseException(response, "Response body exceeds the configured limit of $limitBytes bytes")
