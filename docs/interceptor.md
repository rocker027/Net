# 攔截器

`RequestInterceptor` 在 Net 建立請求前執行，適合加入非敏感的固定參數。OkHttp 的應用層攔截器可處理回應或重送。網路層攔截器在每次實際傳送時執行，適合逐跳驗證登入標頭的目的地。

## 限制登入標頭

請在每一跳先移除舊標頭，再比對協定、完整主機名稱和有效埠。子網域、不同埠及 HTTP 都不應自動繼承登入資訊。需要限制整個請求的目的地時，另見[初始 URL 驗證](config.md)。

```kotlin
NetConfig.initialize(Api.HOST, this) {
    addNetworkInterceptor(GlobalHeaderInterceptor())
}
```

sample 的 `GlobalHeaderInterceptor` 只在已登入、值有效且符合指定 HTTPS 來源時加入當下的 `token`。Debug 本機服務使用回環 HTTP，不會收到這個標頭。Release 的本機示範直接在應用程式內回應。

## 選用的刷新示例

sample 沒有自動啟用 `RefreshTokenInterceptor`。若接入自己的登入協定，必須同時保留前述網路層檢查。範例只對可信來源、已登入、沒有內容的 GET 或 HEAD 處理 401，排除刷新端點。第一次回應在刷新前關閉，成功時最多重送一次。登入失效、刷新期間登入值變更或刷新失敗時不重送。

正式應用程式還需合併並行刷新，檢查工作階段與帳號是否已切換，並決定哪些操作可安全重送。請參閱[整合指南](INTEGRATION.md)。
