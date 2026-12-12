# 如何處理重複請求

| 資料需求 | 建議作法 |
| --- | --- |
| 使用者換了篩選條件，只需要最後一份結果 | [取消先前的工作](cancel.md)，重新讀取 |
| 多位讀者同時需要完全相同的資料 | 由了解工作階段與資料條件的 Repository 合併仍在進行的 GET |
| 之後再次讀取相同內容 | 依伺服器的快取指示使用 [HTTP 快取](cache.md) |

## 只保留最新查詢

```kotlin
var scope: AndroidScope? = null

btnFilter.setOnClickListener {
    scope?.cancel()
    scope = scopeNetLife {
        val result = Get<String>(Api.PATH).await()
    }
}
```

取消不能復原伺服器已執行的寫入。請勿用此方式保證下單或付款只執行一次。

## 合併正在進行的讀取

在 sample 的 Compose 請求畫面選「合并 10 个同时读取的 GET」。十位讀者都加入後，示例才放行本機請求。畫面顯示讀者數、[診斷](diagnostics.md)收到的完成事件數與回傳內容。再按一次會重新請求。

實作在 sample 的 `modern/SharedGetRepository.kt` 與 `modern/DemoRepository.kt`。下例中的 `owner` 由 App 管理，生命週期涵蓋所有等候者。

```kotlin
val repository = SharedGetRepository(owner) { query ->
    netGet<String>(query.endpoint) {
        param("page", query.page)
        setHeader("Accept-Language", query.language)
    }
}
val session = repository.startSession()
val query = SharedGetRepository.Query(Api.MODERN, "zh-TW", 1)

// 需要同一份資料的讀者共用以上物件，各自在自己的協程呼叫
val text = repository.load(session, query)
```

- 同一個 Repository、工作階段、端點、語系及頁碼才共用。登入、登出或權限改變時呼叫 `startSession()` 使舊工作失效。舊結果就算已完成，等待交付時遇到切換也會取消。
- 取消單一等候者不影響其他人。最後一位離開或擁有者結束時會取消底層請求。完成及失敗都移除紀錄，不會跨次快取。
- 此示例只共用字串。不要共用仍需讀取或關閉的 `Response`，也不要合併寫入。真實 App 需自行確認所有會改變資料的條件，包含租戶、權限與其他標頭。不要用明文憑證當索引。
- 此功能留在 sample。核心 `netGet` 與 [冷流 netFlow](state-api.md) 維持原有語意。

## 本機對照

在專案根目錄執行以下測試。輸出的 `NET_SHARED_GET` 位於 sample 兩個變體的 JUnit XML。測試以請求、交付及取消數判斷正確性，不以牆鐘速度判定通過。

```shell
./gradlew :sample:testDebugUnitTest --tests '*SharedGet*Test' \
  :sample:testReleaseUnitTest --tests '*SharedGet*Test'
```

2026-12-12 在 JDK 11、Robolectric API 28 與本機 MockWebServer 上測量。兩組皆用十位重疊讀者、相同方法與查詢、七個位元組的回應、禁止快取及 20 毫秒標頭延遲。伺服器等預期請求抵達後才放行。取消情境會在放行前取消前九位。每個情境先熱身一輪，再交錯順序測六輪。耗時從啟動讀取算到剩餘讀者皆收到資料，以毫秒列出中位數及最小至最大值。

| 情境 | 每輪請求 | 每輪交付 | 每輪取消的 Call | Debug 耗時 | Release 耗時 |
| --- | ---: | ---: | ---: | --- | --- |
| 全部等待，各自請求 | 10 | 10 | 0 | 39.0（37.0 至 42.0） | 38.5（37.1 至 41.5） |
| 全部等待，合併 | 1 | 10 | 0 | 26.9（25.0 至 27.9） | 27.8（25.3 至 28.4） |
| 取消九位，各自請求 | 10 | 1 | 9 | 37.6（37.1 至 37.9） | 38.0（34.3 至 39.8） |
| 取消九位，合併 | 1 | 1 | 0 | 25.9（23.2 至 28.4） | 26.2（23.9 至 28.8） |

兩個變體正式量測共 48 批，無失敗或逾時。另測全部取消時，最後一位離開才取消唯一的 Call。接著連續讀兩次會再送兩個請求。

這組測量刻意製造相同且重疊的讀取，無法推估真實流量中的命中率或裝置延遲。若多個獨立 App 都有相同工作階段與取消需求，且能量出重複流量與合併效益，再評估是否納入核心。現階段也沒有跨帳號自訂離線快取或改變冷流交付次數的依據。
