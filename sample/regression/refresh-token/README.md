# RefreshTokenInterceptor 隔離回歸

執行實際的 `sample/src/main/java/com/drake/net/sample/interceptor/RefreshTokenInterceptor.kt` 原始碼，搭配真實 OkHttp 4.10.0／MockWebServer。測試只使用本機回環位址，不需要帳號或外部服務，也不會初始化 Android。

```bash
# 使用專案的 JDK 17 與已解析的 Gradle 依賴快取
python3 sample/regression/refresh-token/run.py
```

首次執行請先在倉庫根目錄執行 `python3 tools/check_warnings.py`，取得 Gradle Wrapper、Kotlin 和測試相依套件。腳本會把實際攔截器、測試替身和 `gradle/libs.versions.toml` 複製到臨時 JVM 專案，用 `--offline` 編譯與執行。缺少依賴快取或遇到編譯警告時會失敗，執行完會清除臨時專案。

這個目錄不在 Android source set 內，不會打包到 sample。`Net` 的 token 刷新呼叫、`UserConfig` 的 Android 持久化，以及 `Api`、`TokenModel`、`ResponseException` 使用同目錄的最小替身，替身只控制回傳值／失敗並觀察關閉順序。這些檢查不代表 Serialize 持久化、真實 token API、登入流程或 Android 裝置已驗證。

測試涵蓋以下行為。

1. 401 body 在刷新前關閉；重試使用新 token，保留其他標頭。
2. token 已過期時，拋出錯誤且原回應已關閉。
3. 刷新失敗時，原回應已關閉。
4. 非 401 回應由呼叫端負責關閉，不刷新。
5. 未登入時不刷新，保留原回應。
6. token endpoint 不遞迴刷新，保留原回應。
7. 真實 OkHttp 在非空 401 body 後可重試，本機 HTTPS 服務收到更新後的標頭。
8. HTTP、不同主機、子網域與非預期埠的 401 不會觸發刷新。
9. POST 或空白憑證不會觸發刷新。
10. 重新導向至其他來源、HTTP 或刷新端點後的 401 不會觸發刷新。
11. 等待期間登入值變更時不得覆寫新值或重送舊請求。
