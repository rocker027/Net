全局配置应在`Application.onCreate`中配置

## 初始配置

两种方式初始配置, 不初始化也能直接使用

=== "Net初始化"
    ```kotlin
    NetConfig.initialize(Api.HOST, this) {
        // 超时配置, 默认是10秒, 设置太长时间会导致用户等待过久
        connectTimeout(30, TimeUnit.SECONDS)
        readTimeout(30, TimeUnit.SECONDS)
        writeTimeout(30, TimeUnit.SECONDS)
        setDebug(BuildConfig.DEBUG)
        setConverter(SerializationConverter())
    }
    ```

=== "OkHttp构造器初始化"
    ```kotlin
    val okHttpClientBuilder = OkHttpClient.Builder()
        .setDebug(BuildConfig.DEBUG)
        .setConverter(SerializationConverter())
        .addInterceptor(LogRecordInterceptor(BuildConfig.DEBUG))
    NetConfig.initialize(Api.HOST, this, okHttpClientBuilder)
    ```

如果请求指定Path会和上面`Api.HOST`组成Url后发起请求

!!! failure "强制初始化"
    如果是多进程项目(例如Xposed)必须初始化, 因为多进程无法自动指定Context

| 可配置选项 | 描述 |
|-|-|
| setDebug | 例外日誌預設關閉。開啟後僅記錄例外類別和位置 |
| NetConfig.diagnostics | 選用的[請求診斷](diagnostics.md)，可分辨重試、來源、耗時和交付結果 |
| NetConfig.maxResponseBodyBytes | [整包回應大小上限](converter.md)，預設不限，可逐次覆寫 |
| setSSLCertificate | 配置Https证书 |
| trustSSLCertificate | 已棄用，恢復平台信任與主機名稱驗證。詳見 [HTTPS](https.md) |
| setConverter | [转换器](converter-customize.md), 将请求结果转为任何类型 |
| setRequestInterceptor | [请求拦截器](interceptor.md), 全局请求头/请求参数 |
| setErrorHandler | [全局错误处理](error-global.md) |
| setDialogFactory | [全局对话框](auto-dialog.md) |

!!! success "修改配置"
    NetConfig存储所有全局配置变量, 可以后续修改, 且大部分支持单例指定配置

## 重试次数

Net 預設不加裝 `RetryInterceptor`。選用時，只有 GET、HEAD、OPTIONS、TRACE、PUT、DELETE 可重試，且要求內容可重播。一次性、雙工、包含這些內容的 multipart，以及 POST、PATCH 都會略過。

```kotlin
NetConfig.initialize(Api.HOST, this) {
    addInterceptor(RetryInterceptor(3)) // 原始請求以外最多再試三次
}
```

僅處理 408、502、503 和 504，收到 `Retry-After` 就直接交回呼叫端。OkHttp 自己的重新導向、連線復原與後續請求規則仍然適用。建立訂單等寫入需要服務端提供冪等保證，不能靠重試次數保證只執行一次。

### 為重試設定總逾時

Net 不預設整筆請求的時間上限。下例由 App 針對單次 GET 設定 5 秒，初次送出和最多兩次重試共用同一個 OkHttp Call。若共用 client 已安裝重試攔截器，請省略下方的 `addInterceptor`。

```kotlin
val text = netGet<String>("/config") {
    setClient {
        callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        addInterceptor(RetryInterceptor(2))
    }
}
```

當 Call 在等待標頭或讀取回應時到達總逾時，仍在等待的協程可透過 `netResult` 取得 `NetErrorKind.TIMEOUT`。取消協程仍會拋出取消例外。這個限時不包含 App 後續的運算、其他 Call 或 UI 排程。若需要限制整段業務流程，請由呼叫端決定協程的生命週期。

### 在 Sample 重現弱網

開啟 Compose 的 MVVM 或 MVI 範例，每次點擊會建立獨立的請求。Debug 使用本機伺服器，Release 在程式內回應。只有以下三種本機 GET 情境會啟用示範重試。

| 情境 | 預期結果 |
| --- | --- |
| 前兩次 503 | 第三次成功，重複點擊不沿用舊次數 |
| 503 帶 Retry-After | 停在第一個 503，回報 HTTP 錯誤 |
| 慢速 503 | 前兩次分別延遲 200、600 毫秒，各自低於 650 毫秒，但累計會在第二次等待時觸發總逾時 |

先點慢請求，再點成功，可確認新結果不會被較晚回來的舊資料覆蓋。

## 多域名

Net可随时变更请求域名, 以下介绍三种方式

=== "修改Host"
    ```kotlin
    NetConfig.host = Api.HOST_VIDEO
    ```

=== "指定全路径"
    建议使用单例类管理请求Url
    ```kotlin
    object Api {
        const val HOST_IMG = "https://img.example.com"
        const val BANNER = "$HOST_IMG/banner"
        const val HOME = "/home"
    }
    scopeNetLife {
        val banner = Get<BannerModel>(Api.BANNER).await()
        val home = Get<HomeModel>(Api.HOME).await()
    }
    ```

=== "使用拦截器"
    请求指定`tag`, 拦截器中根据tag修改Url, 建议tag为包含域名的枚举或单例
    ```kotlin
    scopeNetLife {
        val data = Get<String>(Api.PATH, GAME).await() // User即为tag
    }
    // 拦截器如何修改请搜索
    ```

## 網路安全設定

Net 不會在合併 Manifest 時加入明文許可，也不會替換 App 的 `networkSecurityConfig`。Android 的預設政策依系統與 targetSdk 而異。正式服務請用 HTTPS，移除只為了處理舊版 Net 衝突而加入的 `tools:replace`。sample 僅在 Debug 對 `127.0.0.1` 配置明文例外，Release 在程式內回傳示範資料。

`requestUrlValidator` 檢查 Net 解析完成的初始網址。以下將目的地限制到固定的 HTTPS 來源，並關閉自動重新導向，避免後續請求繞過初始判斷。

```kotlin
import com.drake.net.NetConfig
import com.drake.net.interfaces.RequestUrlValidator

NetConfig.requestUrlValidator = RequestUrlValidator { url ->
    require(url.isHttps && url.host == "api.example.com" && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty()) { "不允許的 API 來源" }
}
NetConfig.initialize("https://api.example.com", this) {
    followRedirects(false)
    followSslRedirects(false)
}
```

若需要重新導向，請逐跳驗證新網址，再決定是否送出。初始網址檢查不涵蓋自行改寫 URL 的攔截器或直接使用 OkHttp 的呼叫。登入標頭另見[來源檢查](interceptor.md)。

## 網路狀態權限

只有呼叫 `Context.isNetworking()` 的 App 才需自行宣告下列權限。函式庫維持原有 `INTERNET` 權限。

```xml
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
```

連線狀態無法保證伺服器可用，仍需處理實際請求的失敗。
