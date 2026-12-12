Net支持请求返回的数据类型取决于你的转换器实现

# Get<任何对象>(Api.PATH).await()

默认转换器支持返回以下数据类型

| 函数 | 描述 |
|-|-|
| String | 字符串 |
| ByteArray | 字节数组 |
| ByteString | 更多功能的字符串对象 |
| File | 文件对象, 这种情况其实应当称为[下载文件](download-file.md) |
| Response | 所有响应信息(响应体/响应头/请求信息等) |

使用示例

```kotlin
scopeNetLife {
    val headers = Get<Response>(Api.PATH).await().use { response ->
        response.headers("响应头名称") // 返回响应头
    }
}
```

回傳 `Response` 時，由呼叫者負責關閉回應。即使只讀取標頭，也要使用 `use` 或 `close` 釋放 body 與連線資源。

## 整包回應大小上限

`NetConfig.maxResponseBodyBytes` 預設為 `null`，代表不限制。建立請求時會取得當時的全域值，可在該次請求調整或關閉。單位是位元組，`0` 僅允許空內容，負數會在設定時拋出 `IllegalArgumentException`。

```kotlin
// 全域設定。數值僅供示範，請依 API 契約和裝置記憶體調整。
NetConfig.maxResponseBodyBytes = 2L * 1024 * 1024

// 單次覆寫
val result = netResult {
    netGet<String>("/summary") { maxResponseBodyBytes = 64L * 1024 }
}
if (result is NetResult.Failure && result.error.cause is ResponseTooLargeException) {
    // 改用分頁、縮小查詢或提示使用者
}

// 單次關閉
val text = netGet<String>("/legacy") { maxResponseBodyBytes = null }
```

| 讀取方式 | 上限如何套用 |
| --- | --- |
| 內建 `String`、`ByteArray`、`ByteString` 與 `JSONConvert` | 先檢查已知長度，讀取時再計算實際位元組。剛好等於上限時允許。 |
| gzip 或分塊傳輸 | OkHttp 透明解壓後才計數，包含 BOM 等編碼位元組。沒有 `Content-Length` 仍會檢查。 |
| `File`、原始 `Response`、Callback | 下載和串流由各自的讀取者處理。進度監聽不會讓整包讀取略過限制。 |
| [自訂轉換器](converter-customize.md) | 委派給內建整包讀取時才會套用。自行呼叫 `body.string()`、`bytes()` 或讀串流的程式碼須自行控制用量。 |

超限會停止轉換、關閉內容並拋出 `com.drake.net.exception.ResponseTooLargeException`。可讀取 `limitBytes`。它獨立於 `ConvertException`，不會觸發以該例外為條件的 JSON 後備解析。既有 `NetErrorKind` 歸類為 `PARSE`，[診斷](diagnostics.md) 的 `Finished.responseTooLarge` 會是 `true`。請避免對相同內容直接重試。

在 sample 的 Compose 請求畫面選「读取 5 字节，单次上限 4 字节」。本機服務回傳 HTTP 200，畫面顯示超過上限的原因。再選一般成功情境即可確認其他請求保留原設定。

限制的範圍是送進轉換器的資料量。網路、解壓和 Okio 緩衝區可能預讀更多位元組，字串與解析後的物件也可能佔用更多記憶體。大型資源宜改用[檔案下載](download-file.md)或串流。
