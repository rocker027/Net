# 網路日誌

預設關閉 `NetConfig.debug`。以 `setDebug(true)` 開啟時，`Net.debug(Throwable)` 只記錄例外類別與發生位置。直接傳入字串或物件也只會記錄型別與呼叫位置。例外訊息、完整堆疊和原因鏈可能包含登入值或網址，應在受控環境使用除錯器檢查。

## 啟用請求摘要

```kotlin
NetConfig.initialize(Api.HOST, this) {
    setDebug(BuildConfig.DEBUG)
    addInterceptor(LogRecordInterceptor(BuildConfig.DEBUG))
}
```

請求摘要與例外日誌可分別控制。`LogRecordInterceptor` 只在攔截器的 `enabled` 與 `LogRecorder.enabled` 同時開啟時執行。把 `LogRecorder.enabled` 設為 `false` 可停用所有內建請求摘要，停用期間也不會呼叫預覽函式。

| 位置 | 內建日誌內容 |
| --- | --- |
| 請求 | 關聯編號、時間、標準方法與協定 |
| 回應 | 狀態碼和經過時間 |
| 例外 | 固定失敗提示，不輸出原始文字 |

## 從舊版遷移

內建記錄器不讀取請求和回應內容，不記錄完整網址、標頭、表單、multipart 或二進位內容。舊的 `requestByteCount`、`responseByteCount` 只限制省略提示，設為 `-1` 也不會顯示原文。直接使用 `LogRecorder.recordRequest`、`recordResponse`、`recordException` 也遵守相同規則。若使用 Profiler 外掛，能看到的欄位會減少。

自行覆寫預覽、直接寫 Logcat 或使用第三方攔截器時，請避免讀取一次性、雙工或大型內容，也不要傳入任何憑證。直接呼叫 `RequestBody.peekBytes` 會執行 `writeTo`，只適合可重播的內容。指定 `-1` 會讀完整份資料。
