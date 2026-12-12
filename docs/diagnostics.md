# 請求診斷

Net 預設不發送診斷事件。可以在建立請求前指定全域監聽器，也可以在單次請求覆寫或設為 `null` 關閉。

```kotlin
import com.drake.net.NetConfig
import com.drake.net.diagnostics.NetEvent
import com.drake.net.diagnostics.NetEventListener
import com.drake.net.netGet
import kotlinx.coroutines.channels.Channel

val outcomes = Channel<NetEvent.Finished>(capacity = 64)

fun installDiagnostics() {
    NetConfig.diagnostics = NetEventListener { event ->
        if (event is NetEvent.Finished) outcomes.trySend(event)
    }
}

suspend fun readWithoutDiagnostics() = netGet<String>("/status") {
    diagnostics = null
}
```

範例僅示範非阻塞轉送。通道滿時 `trySend` 會失敗，請依 App 需求消費或統計捨棄量。Net 在原執行緒同步通知，回呼可能來自不同執行緒。避免在回呼裡等待、發請求或執行耗時操作。監聽器拋出的 `Exception` 不會改變請求結果。

## 事件順序

一次執行共用一個程序內的數字 `id`。以兩次 503 後成功為例，依序收到 `Started`、三次 `Attempt`、一次 `Headers` 與一次 `Finished`。同一個冷流收集兩次，各有自己的執行編號。

| 事件 | 如何判讀 |
| --- | --- |
| `Started` | 請求設定與全域請求攔截器執行完畢，開始建構實際請求。更早取消或設定失敗時沒有事件。 |
| `Attempt` | 第一次執行編號為 1。Net 的 `RetryInterceptor` 再次送出時帶上 `previousCode`。不另計 OkHttp 內部轉址與連線重試。 |
| `Headers` | 最後回應的狀態碼及來源。分為網路、快取、304 重新驗證及未知。還未收到回應就失敗時沒有此事件。 |
| `Finished` | 每次已開始的執行結束時只發一次。查看 `error`、`attempts`、`bodyBytesRead` 與 `timings`。 |

`error == null` 代表本次正常交付。協程在切回呼叫端前取消會記為 `CANCELLATION`。取得原始 `Response` 或使用 OkHttp Callback 時，以交給呼叫端為準。此時即使 HTTP 狀態為 404 仍可成功交付，後續讀取及關閉由呼叫端負責。

## 數值與隱私

- 時間以毫秒計。總時間包含重試與協程交付。DNS、建立連線、TLS 和送完請求至收到標頭的時間分別累計。連線時間包含 TLS，轉換時間包含讀取內容，各欄不能直接相加。
- `bodyBytesRead` 是交付時 Net 回應包裝器已讀取的位元組數，包含緩衝預讀。原始回應可能仍為 0。快取或重用連線時部分階段不存在，未取得的數值為 `null`。
- 內建轉換器觸發[整包回應大小上限](converter.md)時，`responseTooLarge` 為 `true`。根據長度提早拒絕時，已讀取的資料量可能是 0。
- 原先的 OkHttp `EventListener` 仍會收到事件。Net 診斷僅提供數值與固定分類，不包含網址、標頭、標籤、帳號、內容或例外原文。Net 不上傳資料。
