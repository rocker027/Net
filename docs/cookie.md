可自行實作 OkHttp 的 `CookieJar`，或使用本 fork 提供的持久化 `PersistentCookieJar`。

```kotlin
NetConfig.initialize(Api.HOST, this) {
    // 登入工作階段不落盤，含有效期限的 Cookie 仍會保存。
    cookieJar(PersistentCookieJar(this@App, persistSessionCookies = false))
}
```

舊建構子預設保留原有行為，會把 Session Cookie 寫入 SQLite。建議新專案明確使用 `persistSessionCookies = false`。沒有有效期限的 Cookie 只由目前實例持有，重建實例後失效。首次開啟資料庫時會移除舊版保存的 Session Cookie。相同身分的持久與工作階段 Cookie 互相替換，過期或登出清除後不會恢復舊值。

每個帳號請共用一個實例，避免不同模式共寫同一資料庫。需要隔離時使用不同的 `dbName`。SQLite 內的持久資料不會自動加密，請依敏感度設定 App 的備份與裝置轉移規則。

## 管理 Cookie

| PersistentCookieJar | 描述 |
|-|-|
| addAll | 依 `name`、`domain`、`path` 儲存 Cookie；相同身分更新，不同網域或路徑可共存 |
| getAll | 取得適用指定 URL 主機的全部有效 Cookie，不篩選路徑或 HTTPS 條件 |
| remove | 刪除適用指定 URL 主機的 Cookie，可指定名稱；涵蓋所有路徑 |
| clear | 删除客户端全部Cookie |

`host-only` Cookie 只適用原主機，`Domain` Cookie 可由符合網域條件的子網域共用。`getAll` 用於管理 Cookie；實際送出請求時，`loadForRequest` 才以 `Cookie.matches(url)` 檢查主機、路徑與 HTTPS 條件。

`remove(url)` 或 `remove(url, cookieName)` 也會刪除適用該主機的共用 `Domain` Cookie。因此，刪除後其他適用的子網域也無法再使用同一筆 Cookie。

## 舊資料遷移

資料庫從 v1 升到 v2 時，會在同一交易內依 `rowid` 順序處理舊資料。相同 `name`、`domain`、`path` 的身分，以最後一筆可解析紀錄為準。有效紀錄會寫入，較新的已過期紀錄則刪除先前搬入的同身分 Cookie，避免舊值重新生效。無法解析的紀錄略過。

舊版已覆寫掉的 Cookie 無法由遷移復原。

## 清除 Cookie

可通过客户端获取到已配置cookieJar
```kotlin
(NetConfig.okHttpClient.cookieJar as? PersistentCookieJar)?.clear()
```

!!! note "隔绝Cookies共享"
    为`PersistentCookieJar`指定不同`dbName`阻止不同的客户端共享Cookies
