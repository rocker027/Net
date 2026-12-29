# Net fork 相容基線（COMPAT）

- **建立日期**：2026-10-06
- **更新日期**：2026-12-29
- **上游**：liangjingkanji/Net `3.7.0`（功能提交 `1d4f621`）
- **本倉庫 HEAD（開工時）**：`0d2ab60`（`rocker027/Net`）
- **Initiative**：`AISDLC-2026-1006-net-compat-fork`

## 開發版安全預設與遷移

升級後請重新編譯使用端，讓 Kotlin 行內函式的取消與回應交付修正生效。直接呼叫 `Net.debug` 也只會記錄型別與位置。

- App 自行決定網路安全政策。舊版信任全部憑證的入口改為驗證憑證與主機名稱。私有 CA 見 [HTTPS](docs/https.md)。
- 例外日誌預設關閉。內建網路日誌只保留傳輸摘要。登入標頭應[逐跳驗證目的地](docs/interceptor.md)。
- [下載](docs/download-file.md)預設先寫暫存檔。手動加裝的[重試攔截器](docs/config.md)僅重送可重播、冪等且符合暫時錯誤條件的請求。
- [Cookie](docs/cookie.md) 保留舊建構子行為。建議在新建構子明確指定 `persistSessionCookies = false`。
- sample 的 Release 預設不簽署。建置、合成簽章測試與既有憑證處理見[發行說明](docs/RELEASE.md)。

## 依賴矩陣（目前原始碼基線）

| 元件 | 版本 | 說明 |
| --- | --- | --- |
| OkHttp | **4.10.0** | `gradle/libs.versions.toml` 的 `okhttp`，Net 使用 compileOnly |
| Coroutines | 1.6.4 | 函式庫編譯、測試和使用端範例採相同版本 |
| Kotlin | 2.1.0 | 語言版本 1.9、JVM 1.8。AAR 的 POM 維持 stdlib-jdk8 1.8.10 |
| 建置工具 | AGP 8.13.1、Gradle 8.13 | JDK 17、Build Tools 35.0.0 |
| compileSdk | **36** | net 與 sample 一致。另以 SDK 33 編譯透過 POM 引用 AAR 的 Java 與 Kotlin 接入端。sample 的 targetSdk 保持 33，接入 App 自訂目標版本 |
| minSdk | **21** | 對齊 OkHttp 4.10.0 的 Android 5.0 最低要求；API 19–20 不在支援範圍 |

**OkHttp 5.x（含 5.3.2／Issue #266）**：列為對照風險線，首版**不**宣稱支援；修掉 internal API 後再單開矩陣驗證。

## Maven 座標建議

沿用上游 JitPack 習慣，避免與 `com.github.liangjingkanji:Net` 同時引入：

| 項 | 建議 |
| --- | --- |
| Group / Artifact | `com.github.rocker027:Net`（JitPack） |
| 首版 Tag | `3.7.0-compat.1` |
| 後續 | `3.7.0-compat.2`（2026-10-07 本機發布）、`3.7.0-compat.3`（目前原始碼版本，尚未發布）…；行為穩定後可考慮 `3.8.0` |
| Package | 暫留 `com.drake.net`（降低 App 遷移成本）；若需強制與上游隔離再另開 rename epic |

以下座標供本機 Maven 發布使用；目前原始碼修正須重新建置 AAR。尚未發布遠端 Tag，不可直接假設 JitPack 已有對應成品。先依 [docs/RELEASE.md](docs/RELEASE.md) 完成本機發布並設定 `mavenLocal()`：

```gradle
implementation 'com.github.rocker027:Net:3.7.0-compat.3'
```

## 並行工作區

| Worktree | 分支 | 範圍 |
| --- | --- | --- |
| `.worktrees/fix-compat-p0` | `fix/compat-p0` | NET-001／002（internal API、ForceCache 停用） |
| `.worktrees/fix-cancel` | `fix/structured-concurrency` | NET-003（取消／結構化併發） |

合併順序建議：先合 `fix/compat-p0`，再合 `fix/structured-concurrency`（衝突面小）。

## P0 已完成行為變更（compat 分支）

- 刪除 `okhttp3.OkHttpUtils`（`$okhttp`／DiskLruCache 逃逸艙）
- Builder tags／headers 改 `NetRequestMeta` 側車＋公開 API
- **ForceCache 停用**（stub；`CacheMode` 不再生效）；標準 `okhttp3.Cache` 仍可用
- `closeQuietly` 改庫內實作
- **NET-003**：`async(Dispatchers.IO)`＋`awaitExecute` 綁定 `Call.cancel`
- **NET-004**：`setBaseUrl()` 請求級 Base；`NetConfig.requestUrlValidator`；拼接契約 `NetUrl.join`（`base + path`）

### Builder 標頭與 tag 互通

`Net.get()`／`Net.post()` 的預設 Builder 讓 `headers()` 與原生標頭 setter 共用狀態，依呼叫順序生效。自行替換 `BaseRequest.okHttpRequest` 為原生 `Request.Builder` 時，仍可正常使用 `BaseRequest.setHeader`／`addHeader`／`removeHeader`。

直接在外部原生 Builder 使用 Net 的 `headers()` 擴充時，取得的是側車快照：先設定 URL 才能讀到既有標頭與 tag；編輯後在 `build()` 前呼叫 `flushNetMeta()`，變更於 flush 時套用。

```kotlin
import com.drake.net.request.flushNetMeta
import com.drake.net.request.headers
import okhttp3.Request

val builder = Request.Builder()
    .url("https://api.example.com/health")
    .header("X-Mode", "old")
builder.headers().set("X-Mode", "new")
val request = builder.flushNetMeta().build()
```

側車只比對快照內容，無法辨識未設 URL 時對既有原生標頭的 `removeAll()`，也無法將「設回快照中的同值」視為新修改。若需混用側車與原生 setter，先 flush 側車修改，再呼叫原生 setter，避免把快照當成即時標頭編輯器。

### 請求級 Base 用法

```kotlin
scopeNetLife {
    val result = Get<String>("/health") {
        setBaseUrl("https://api-b.example.com") // 覆蓋本請求，不改全域 Host
    }.await()
}
```

完整 URL 仍不拼接 Base／Host。

## 3.7.0-compat.2：消費端相容修正（2026-10-07；`AISDLC-2026-1007-net-compat-fixes`）

dc-ned-android 以 OkHttp 5.3.2、協程 1.10.2 消費 `3.7.0-compat.1` 時發現下列缺陷，已修正並以 RED→GREEN 測試鎖定：

| 項目 | 修正前 | 修正後 | 測試 |
| --- | --- | --- | --- |
| 協程取消（NET-003） | `invokeOnCompletion` 要等 Job 完成才回呼，Job 又阻塞在 `execute()`，Call 從未被取消；`viewModelScope` 取消、`withTimeout` 都要等到回應 | 改用 `executeCancellable`：只用公開 API，在 `Dispatchers.Unconfined` watcher 上立即 `Call.cancel()`，涵蓋等待回應與讀 body；正常完成不會誤取消；協程被取消或 Call 被 `cancelId`／`cancelGroup`／`fastest` 單獨取消時，讀 body 的 IO 失敗以取消結束並保留原因 | `CancellationTest` |
| 請求級 Base（NET-004） | 全域 Host 為空時 `Net.get("/p") { setBaseUrl(b) }` 在 block 前拋 `URLParseException`；`setBaseUrl` 會丟掉之前 `param()` 加的 query | 沒有可用 Base（未設 `setBaseUrl` 且全域 Host 為空或無效）時，先以佔位地址 `https://net.invalid/` 累積 query，`setBaseUrl` 或建立請求時再解析；`setBaseUrl` 保留目前 query | `BaseUrlResolutionTest` |
| `Deferred.parent` | 以協程 1.6.1 編譯的 `NetDeferred` 缺 1.9+ 的 `Job.getParent()`，讀取拋 `AbstractMethodError` | 以相同 JVM 簽名提供 `parent`，反射轉呼叫底層 Deferred；consumer rules 保留 `Job.getParent` 名稱 | `NetDeferredTest` |
| 多個進度監聽器 | 共用的 `progress.finish` 被第一個監聽器設為 true，其餘收不到完成事件 | 迴圈前固定本次狀態 | `ProgressListenersTest` |
| `NetErrorKind`（NET-005） | 預設轉換器對非 2xx 拋的 `ConvertException` 一律歸為 `PARSE` | 4xx → `HTTP_CLIENT`、500 以上 → `HTTP_SERVER`（與 `JSONConvert` 一致），其餘維持 `PARSE` | `NetErrorKindTest` |

**行為變更**：
- 沒有可用 Base 時，`URLParseException` 由 `Net.get()` 當下改為建立請求時拋出（`execute()`、`toResult()`（不包成 `Result.failure`）、協程內）。明確設定的 Base 無效，或全域 Host 可用但拼接結果無效時，仍在設定當下拋出。
- 延後解析的請求使用建立請求當下的全域 Host，而不是 `setPath` 當下的快照。
- 延後解析期間 `httpUrl` 是佔位地址：`RequestInterceptor` 讀到的是佔位值；直接指定新的 `httpUrl` 會取代佔位地址；自訂子類覆寫 `buildRequest()` 時必須改用 `resolveUrl()`。
- `execute<Response>()`／回傳 `Response` 時，body 在綁定範圍外讀取，取消不會中止這段讀取。
- `awaitExecute` 與 `Get` 等是 public inline 函式，消費端需以新 AAR 重新編譯才會帶入取消修正。

**當時的驗證範圍**：本 repo 測試基線為 OkHttp 4.10.0、協程 1.6.1（`:net:testDebugUnitTest` 27 項；測試以 `unitTests.returnDefaultValues` 執行，限制見 `net/build.gradle`）。OkHttp 5.3.2、協程 1.10.2 由 dc-ned-android 以重建的 AAR 暫時驗證：相容測試、`.parent` 讀取、Net 作用域內 `withTimeout(300)` 約 306ms 結束、R8 保留全部 Net 的 Release 建置。尚未在真機與 Release 混淆後實際執行。

## MVVM／MVI／Compose API（2026-10-22；目前原始碼）

- 新增 `netGet` 等八種 main-safe suspend 請求及 `BaseRequest.await`，沿用既有 request／converter／取消綁定。
- 新增 `NetResult`、`NetState`、`netResult`、`netFlow` 與明確選用的錯誤分發器。核心不加 Compose 依賴；sample 提供 Compose 範例。
- 保留既有 Get／Post／Scope／errorHandler。新 dispatcher 不自動呼叫舊 Toast handler。
- `NetErrorKind.of` 對任意深度取消優先分類，避免 converter 包裝掩蓋取消；cause 循環會終止。原生 SocketTimeoutException → TIMEOUT，其他原生 IOException → NETWORK。
- 新 API 需重新建置接入，未更新版本號、dist AAR 或執行發布。行為與遷移見 [state-api](docs/state-api.md)。

## Compose／ViewBinding／DataBinding 整合（2026-11-08；`AISDLC-2026-1108-net-ui-binding`；目前原始碼）

| 項目 | 修正前 | 修正後 | 測試 |
| --- | --- | --- | --- |
| 進度回呼 | 每次回呼傳同一個可變 `Progress`；寫入 StateFlow、Compose state、`ObservableField` 時因相等而不再通知 | 每次回呼傳獨立快照，之後的更新不改動已交出的實例；多監聽器仍各自收到 finish | `ProgressListenersTest` |
| `Fragment.scopeDialog` | 只跟 Activity 生命週期，Fragment 的 view 銷毀後仍執行 | Fragment 的 view 銷毀時也取消並關閉對話框 | `FragmentScopeLifecycleTest` |
| `Fragment.scopeLife`／`scopeNetLife` | 每次呼叫都在 `viewLifecycleOwnerLiveData` 留一個觀察者直到 Fragment 銷毀 | 已有 view 時直接綁定目前 view；尚無 view 時綁定下一個 view 後移除觀察者 | `FragmentScopeLifecycleTest` |
| `View.scopeNetLife`、`StateLayout.scope`、`PageRefreshLayout.scope` | 祖先鏈尚無 LifecycleOwner（例如尚未加入父層的 view）時永遠不會自動取消 | 第一次 attach 時再找 owner 並綁定；已 attach 仍找不到時記錄 debug 日誌 | `ViewScopeLifecycleTest`（`View.scopeNetLife`；另兩者共用同一 helper，因 BRV 為 compileOnly 未直接測） |

**行為變更**：
- 保存 `Progress` 參考並期待它被後續回呼更新的程式，需改成每次回呼讀取新值。
- 在 Fragment 呼叫 `scopeDialog` 的區塊，導航離開（view 銷毀）時會被取消。需要跨 view 重建保留的請求請改由 ViewModel 發起。
- 在 `onCreate` 等尚無 view 時呼叫 `Fragment.scopeDialog`，會在下一個 view 銷毀時取消。
- view 銷毀造成的取消會讓 `finally` 帶著 `CancellationException` 執行（`catch` 不會因取消被呼叫）；使用 `Dispatchers.Main` 時在 `onDestroyView` 之後，不可存取 binding。
- 不變的限制：Fragment 版作用域在 `onDestroyView` 之中或之後呼叫、且之後沒有新 view，或用於沒有 view 的 DialogFragment 時，不會自動取消。在 owner 已銷毀的 view 上建立 View 作用域也不會自動取消（已於下一節 `AISDLC-2026-1108-net-scope-retention` 修正）。
- `Interval.life(fragment)` 維持原行為（每個 view 都綁定），因為 Interval 可重複啟動。
- `Flow.launchIn(owner)` 行為不變，只補文件：Fragment 請傳 `viewLifecycleOwner`。

sample 新增 ViewBinding 與 DataBinding 畫面，與 Compose 共用 `DemoMvvmViewModel`；文件見 [view-system](docs/view-system.md)。未更新版本號、dist AAR 或執行發布。

## 作用域保留與綁定剩餘問題（2026-11-08；`AISDLC-2026-1108-net-scope-retention`；目前原始碼）

| 項目 | 修正前 | 修正後 | 測試 |
| --- | --- | --- | --- |
| 生命週期觀察者保留作用域 | `LifecycleOwner.scopeLife／scopeNetLife`、Fragment 版與 View 版作用域的觀察者強引用作用域，完成後仍連同回呼留到 owner 銷毀 | 觀察者強引用 SupervisorJob、弱引用作用域；完成後可回收，執行中的作用域仍在事件時取消（含取消網路請求） | `ScopeRetentionTest`、`AndroidScopeTest` |
| `scopeDialog` 的 Activity 觀察者 | 建構時註冊，從不移除 | 作用域執行期間註冊（start 到最後一個 launch 結束），結束時在主執行緒關閉對話框並移除；同一作用域還有其他 launch 時保留（已由下一節改為綁定 Activity 生命週期） | `ScopeRetentionTest` |
| owner 已銷毀的 View 作用域 | 綁到已銷毀的 owner，永遠不會自動取消 | 視同尚無 owner，下一次 attach 時重新查詢並綁定；請求照常執行 | `ScopeRetentionTest.scopeCreatedOnReusedRootBindsToTheNewViewLifecycle` |
| `StateLayout.scope` 測試 | BRV 只在 compileOnly，沒有直接測試 | net 加入 BRV testImplementation，直接測試綁定與完成後回收 | `ScopeRetentionTest` |
| internal helper | bytecode 為 public，Java 可呼叫 | 加上 `@JvmSynthetic` | 編譯 |

**行為變更**：
- 生命週期事件只取消一次並移除觀察者。作用域取消後無法再使用，一般情況與原本重複呼叫 `cancel()` 的結果相同。
- 子類覆寫 `cancel()` 加入額外副作用時：只會在第一次事件呼叫一次；作用域已完成並被回收時，只取消其 Job，不呼叫子類的 `cancel()`。
- 觀察者物件本身（不含作用域）仍保留到事件發生或 owner 銷毀。
- 子類覆寫 `coroutineContext` 時必須保留父類的 Job（例如 `super.coroutineContext + CoroutineName(...)`）；換成另一個 Job 時，弱引用的可達性保證不成立。
- `scopeDialog` 的作用域上若另有 kotlinx `launch`、直接呼叫的 `Get` 等子協程，只有作用域的 `launch(block)` 結束時會移除 Activity 觀察者，而且要當下沒有其他子協程。觀察者因此可能保留到 Activity 銷毀，或同一作用域下一個 `launch(block)` 結束，與舊版的「保留到 Activity 銷毀」相比沒有更差。（已由下一節 `AISDLC-2026-1109-net-scope-followup` 改為綁定 Activity 生命週期。）
- `scopeDialog` 結束時，關閉對話框改在主執行緒執行。背景執行緒投遞的顯示區塊若晚於結束才執行，會直接略過，不顯示也不註冊。使用者的 `finally` 回呼拋錯時，仍會關閉對話框並移除觀察者。（觀察者部分已由下一節改為綁定 Activity 生命週期；略過顯示的條件另加上作用域已取消、Activity 已銷毀。）
- view 在 owner 銷毀後不再 attach 時，作用域不會自動取消（與舊版相同）。
- `PageRefreshLayout.scope` 與 StateLayout 共用同一個 helper，沒有獨立測試。（已於下一節補測試。）
- `ViewModel.scopeLife／scopeNetLife` 的 `addCloseable` 仍強引用作用域到 ViewModel 清除為止，不在本次範圍。（已於下一節修正。）

## ViewModel 與 Dialog 作用域保留（2026-11-09；`AISDLC-2026-1109-net-scope-followup`；目前原始碼）

| 項目 | 修正前 | 修正後 | 測試 |
| --- | --- | --- | --- |
| `ViewModel.scopeLife／scopeNetLife` | `addCloseable(scope)` 強引用作用域到 ViewModel 清除 | 放入只弱引用作用域的 Closeable；完成後可回收，執行中的作用域仍在清除時取消 | `ViewModelScopeRetentionTest` |
| `scopeDialog` 的生命週期 | Activity 觀察者只在 launch 期間註冊；區塊結束後才開的 kotlinx 子協程，Activity 銷毀時不會取消 | 以 Activity 為 lifecycleOwner，由弱引用觀察者在 ON_DESTROY 取消整個作用域；覆寫 `cancel()` 先關閉對話框，Activity 銷毀時同步關閉 | `DialogScopeLifecycleTest` |
| `PageRefreshLayout.scope` 測試 | 沒有直接測試 | 補上綁定、取消與完成後回收測試；net 測試依賴加入 material 1.3.0 | `ScopeRetentionTest` |

**行為變更**：
- `DialogCoroutineScope` 的 `cancel()` 會先關閉對話框，包括使用者主動呼叫時；關閉失敗仍會取消作用域。
- 背景執行緒投遞的顯示區塊執行時，若作用域已結束、已取消或 Activity 已銷毀，就不顯示對話框。
- 作用域結束且沒有其他子協程時，解除對話框的取消監聽器，呼叫端重複使用的 dialog 不會留住作用域。
- 已知限制：作用域上另有 kotlinx 子協程、且 `launch(block)` 在投遞的顯示區塊執行前就結束時，對話框仍可能顯示，直到使用者取消或 Activity 銷毀。（已於下一節修正。）
- 每次呼叫 `scopeDialog` 會在 Activity 留一個小型觀察者，到 Activity 銷毀為止。觀察者不留住作用域與回呼，與其他作用域相同。
- ViewModel 的 closeable 集合仍會累積小型的取消物件，到 ViewModel 清除為止，但不再留住作用域。

## 作用域取消與上傳進度（2026-12-12；`AISDLC-2026-1212-net-scope-upload`；目前原始碼）

- [對話框](docs/auto-dialog.md)只由最後取得視窗的作用域管理。同一作用域的重疊工作全部結束才會關窗，其他 kotlinx 子協程不再延長監聽器的存活時間。
- [生命週期](docs/view-system.md)綁定涵蓋未進入 STARTED 的 Fragment view。已銷毀的 Activity 不會再啟動工作。取消網路作用域時只掃描一次請求群組。
- [上傳進度](docs/progress.md)按每次寫入計算。一般上傳成功沖出緩衝後才通知完成，空檔與未知長度也會回報實際位元組數。這不保證 HTTP 回應成功。

## 尚未完成

- OkHttp 5.x 對照矩陣
- ForceCache 獨立重建（P2）
- R8／消費端 AAR 真機驗證
- 打 Tag `3.7.0-compat.1`、`3.7.0-compat.2` 並推送（需授權）

## NET-005～007

- `NetErrorKind` 錯誤分類；`SilentNetErrorHandler`；修正 `NetUnknownHostException` Toast 漏網
- `NetTag.RequestContext`＋`setRequestContext`；`docs/INTEGRATION.md`
- `:net:testDebugUnitTest`；`.github/workflows/ci.yml`；`docs/RELEASE.md`

## 結果運算子、進度 lambda 與來源標頭（2026-12-29；`AISDLC-2026-1229-net-ergonomic-helpers`；目前原始碼）

只新增 API，沒有修改既有公開簽章。

- `NetState`／`NetResult` 運算子、`NetFailure` 讀取器、`emitNet`，見 [state-api](docs/state-api.md)。
- `onDownloadProgress`／`onUploadProgress`，見 [progress](docs/progress.md)。
- `HttpUrl.isTrustedOrigin` 與 `OkHttpClient.Builder.addOriginHeader`，限制見 [interceptor](docs/interceptor.md)。

`isRetryable` 與 `RetryInterceptor` 共用同一組狀態碼，`RetryInterceptor` 的行為沒有改變。`netResult` 的失敗分類抽成與 `toNetResult` 共用的內部函式，行為沒有改變。

原始碼層面的注意事項：子類別或使用端若已有同名成員／擴充（例如 `onUploadProgress`），呼叫解析可能改變。新 API 需重新建置接入。版本號改為 `3.7.0-compat.3`，尚未執行發布。先前發布的 `3.7.0-compat.2` 不含這些 API。

## 3.7.0-compat.3：lambda 自身逾時改判（2026-12-29；`AISDLC-2026-1229-net-ergonomic-helpers`）

- 行為變更：`addOriginHeader` 的 lambda 內 `withTimeout` 到期，原本被當成呼叫端取消。`netResult` 直接拋出、`launch` 後續不執行、`emitNet` 停在 Loading。現在是一般失敗（`NETWORK`、不可重試。`callTimeout` 在 lambda 執行中到期時，協程入口則為 `TIMEOUT`，可重試）。原例外在 `ProtocolException` 的 `cause` 的 `suppressed`。診斷事件的錯誤類型由 `CANCELLATION` 變為 `NETWORK`。
- `OriginHeader.kt` 因此引用 coroutines 類別。消費端本來就必須自行提供 coroutines。
- 移除 GitHub Actions workflow。檢查改在本機執行，見 [docs/RELEASE.md](docs/RELEASE.md)。
