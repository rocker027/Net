# 例外追蹤

Net 的例外日誌預設關閉。需要追蹤時，請只在開發環境啟用。

```kotlin
NetConfig.initialize(Api.HOST, this) {
    setDebug(BuildConfig.DEBUG)
}
```

`Net.debug` 在 Logcat 記錄型別和發生位置。對例外使用第一個堆疊位置，其他物件則使用呼叫位置。不會對傳入物件呼叫 `toString()`，也不會印出字串原文、請求網址或例外原因鏈。

自訂錯誤處理器或第三方記錄器仍須自行避免輸出敏感內容。請求狀態與耗時可參考[網路日誌](log-recorder.md)。
