# HTTPS 憑證

一般公開網站直接使用 OkHttp 預設的系統信任庫和主機名稱驗證即可。憑證過期、主機名稱不符或憑證鏈不受信任時，請先修復伺服器設定。

## 指定私有 CA

請從可信管道取得 CA 憑證。下例把信任範圍限於這次請求使用的用戶端，且仍會驗證主機名稱。

```kotlin
scopeNetLife {
    val data = Get<String>("https://api.example.com/status") {
        setClient {
            setSSLCertificate(resources.assets.open("private-ca.pem"))
        }
    }.await()
}
```

傳入一份或多份 CA 會以指定的憑證建立信任庫，不會自動合併平台信任庫。輸入為空或解析失敗時會拋出例外。Net 會關閉交付的憑證串流。

## 雙向 TLS

若伺服器也驗證用戶端，請同時提供含私鑰與憑證鏈的 BKS 串流和非空白密碼。缺少其中一項、格式錯誤或無法載入金鑰時，初始化會失敗。請勿將私鑰或密碼放進版控、APK 資源或日誌。

## 舊版遷移

- 移除 `trustSSLCertificate()`。保留的舊入口已棄用，呼叫會恢復平台憑證驗證和 OkHttp 的主機名稱驗證。
- `setSSLCertificate(trustManager = null)` 使用平台信任管理器。要連線到私有 CA，請明確傳入 CA。
- `Https.UnSafeTrustManager`、`Https.UnSafeHostnameVerifier` 已棄用，內建設定不再依賴這兩個可變欄位。
- 自行傳入驗證器或自行建立 OkHttp 用戶端時，驗證責任由應用程式承擔。
