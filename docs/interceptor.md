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

## 函式庫的來源標頭

`addOriginHeader` 把上面的規則做成一個呼叫。它自行註冊成網路層攔截器，每一跳先移除指定名稱的所有標頭，確認目的地可信後才向 lambda 取值並加上。

```kotlin
import com.drake.net.okhttp.addOriginHeader
import okhttp3.HttpUrl.Companion.toHttpUrl

NetConfig.initialize("https://api.example.com", this) {
    addOriginHeader("Authorization", "https://api.example.com".toHttpUrl()) { request ->
        session.accessToken?.let { "Bearer $it" }
    }
}
```

### 什麼時候會附帶

下列三項都成立才附帶：

1. 這一跳的網址屬於清單內來源。
2. 請求起始的網址也屬於清單內來源。
3. 這一跳實際走 TLS 連線。

來源比對協定、完整主機名稱與有效埠，不含路徑。子網域、不同埠與 HTTP 都不算同一來源。

第 2 項代表外部網址轉址到你的 API 時**不會**附帶憑證。否則外部伺服器可以用 `Location` 指定路徑，讓你的 App 帶著憑證呼叫它（307／308 還會保留方法與請求內容）。同樣原因，下列情況也不附帶：

- 起始網址是 `http://`，再轉址或升級到 `https://`。請直接用 HTTPS 起始。
- 起始網址是佔位網址，由應用層攔截器改寫成真正的主機。

### 使用規則

- 同一名稱可列多個來源，在 lambda 內用 `request.url` 決定值。同一名稱不能註冊第二次。
- 該名稱由攔截器獨占。呼叫端或應用層攔截器自行設定的同名標頭會被移除或取代。需要依請求改值時，在 lambda 內依 `request` 判斷。
- lambda 回傳 `null`、空字串，或只含空格與 tab 時不附帶。
- 值含可見 ASCII、空格、tab 以外的字元（含只有換行）時拋 `ProtocolException`，請求不送出，訊息不含該值。
- lambda 拋出任何例外都包成 `ProtocolException`，只有 `Error` 原樣外拋。包含 `IOException` 與 `CancellationException`：原樣外拋時，OkHttp 可能無限重試，或讓直接 `enqueue` 的呼叫端當掉。原例外放在 `cause`，下一條的自身逾時除外。
- lambda 自身逾時算一般失敗，不算取消。判準是原因鏈中第一個取消例外為 `TimeoutCancellationException`，例如 lambda 內的 `withTimeout` 到期。此時 `cause` 是 `IOException`，原例外放在它的 `suppressed`。呼叫端協程本身被取消或逾時時，`netGet`、`netResult` 仍回取消。
- lambda 失敗的原因鏈中有取消例外，且第一個不是 `TimeoutCancellationException` 時，結果依入口而不同。這包含被其他例外包住的取消，以及刻意把逾時包成取消例外。`netResult`、`netFlow`、`emitNet` 與 `toNetResult` 仍判為取消。直接呼叫 `netGet`、`await`、`execute` 時，外層不是取消例外，取消在 cause 鏈內。預設的 `NetErrorHandler` 不會略過它，例如 `scopeNetLife` 會當成請求失敗來提示。
- lambda 失敗的原因鏈中沒有取消例外時（例如 lambda 自己連網逾時、DNS 失敗），以及 lambda 自身逾時，經 Net 後，`kind` 是 `NETWORK` 而不是 `TIMEOUT`，`isRetryable` 是 `false`，預設提示是 `request_failure`。需要原因時用 `findCause<SocketTimeoutException>()` 等讀取。自身逾時的原例外不在 cause 鏈上，要用 `findCause<ProtocolException>()?.cause?.suppressed` 讀取。`callTimeout` 在 lambda 執行中就到期時例外：`netGet`、`await` 等協程入口依逾時處理，`kind` 是 `TIMEOUT`，`isRetryable` 是 `true`。同步的 `execute()`、`toResult()` 不做這個轉換，預設提示是 `net_other_error`。
- 不接受明文來源、空清單、不合法的標頭名稱，以及 `Host`、`Content-Length`、`Transfer-Encoding`、`Connection`。
- 只想做比對時使用 `HttpUrl.isTrustedOrigin(origin)`。

### 回應物件與快取

清單內來源的那一跳，佔位值放在 `response.networkResponse?.request`（轉址時還有 `priorResponse?.networkResponse?.request`）。`response.request` 看不到佔位值，不要用它判斷有沒有送出。`redacted` 表示有送出，`not-sent` 表示沒有送出。

由註冊了該名稱、且清單含該來源的 client 寫入的快取，回應帶 `Vary: <名稱>` 時不會被重用，登入前後、不同帳號不會拿到彼此的內容。

- 上述保證不涵蓋其他 client 寫入的快取，包含沒註冊的，以及清單不含該來源的。它們不放佔位值，寫入的匿名回應之後可能被直接取用。不要讓它們和上述 client 共用同一個 `Cache`（`setClient` 與 `newBuilder()` 衍生的 client 會共用）。首次導入時清一次快取。
- 伺服器沒有送 `Vary` 時，快取只以網址區分。切換帳號時由 App 清快取。
- 不要把回應物件裡的佔位值原樣帶到下一個請求，快取會視為相符。

### 限制

- **WebSocket 不受保護**。OkHttp 不對 WebSocket 執行網路層攔截器，既不附帶，也不移除呼叫端預設的同名標頭。
- **請最後註冊**。之後註冊的網路層攔截器讀得到值，也能在任何一跳重新加上同名標頭。
- `EventListener.requestHeadersEnd` 的 `request` 與 `responseHeadersEnd` 的 `response.request` 含原值，佔位值不涵蓋這兩個回呼。記錄事件時不要輸出標頭。
- 你的 API 轉址到外部、外部再轉回你的 API 時，回來的那一跳會附帶。
- 比對的是網址，不核對呼叫端自行設定的 `Host` 標頭。
- client 停用憑證或主機名稱驗證時，本功能無法防中間人。
- 本機回環的 HTTP 除錯服務不會收到標頭。

## 選用的刷新示例

sample 沒有自動啟用 `RefreshTokenInterceptor`。若接入自己的登入協定，必須同時保留前述網路層檢查。範例只對可信來源、已登入、沒有內容的 GET 或 HEAD 處理 401，排除刷新端點。第一次回應在刷新前關閉，成功時最多重送一次。登入失效、刷新期間登入值變更或刷新失敗時不重送。

正式應用程式還需合併並行刷新，檢查工作階段與帳號是否已切換，並決定哪些操作可安全重送。請參閱[整合指南](INTEGRATION.md)。
